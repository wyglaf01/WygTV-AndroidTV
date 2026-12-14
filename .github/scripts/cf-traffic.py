#!/usr/bin/env python3
"""Pull wyglaf.com traffic from Cloudflare's analytics API (read-only).

Writes traffic.json (aggregate numbers only) and prints a short summary.
Each query is tried on its own, so one missing permission doesn't stop the rest.
"""
import datetime as dt, json, os, sys, urllib.request, urllib.error

TOKEN = os.environ.get("CLOUDFLARE_API_TOKEN", "")
ACCOUNT = os.environ.get("CLOUDFLARE_ACCOUNT_ID", "")
ZONE_NAME = os.environ.get("ZONE_NAME", "wyglaf.com")
API = "https://api.cloudflare.com/client/v4"
out = {"zone": ZONE_NAME, "errors": {}}


def call(path, body=None):
    req = urllib.request.Request(API + path, data=json.dumps(body).encode() if body else None,
                                 headers={"Authorization": "Bearer " + TOKEN,
                                          "Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            return json.load(r)
    except urllib.error.HTTPError as e:
        return {"success": False, "http": e.code, "errors": [e.read().decode()[:400]]}


def gql(name, query, variables):
    r = call("/graphql", {"query": query, "variables": variables})
    if r.get("errors"):
        out["errors"][name] = r["errors"]
        return None
    return r.get("data")


v = call("/user/tokens/verify")
out["token_status"] = (v.get("result") or {}).get("status") or v.get("errors")

z = call("/zones?name=" + ZONE_NAME)
zone_id = (z.get("result") or [{}])[0].get("id") if z.get("result") else None
if not zone_id:
    out["errors"]["zone_lookup"] = z.get("errors") or "zone not visible to this token"
if not ACCOUNT and z.get("result"):
    ACCOUNT = z["result"][0].get("account", {}).get("id", "")

today = dt.date.today()
d30 = (today - dt.timedelta(days=30)).isoformat()
now = dt.datetime.now(dt.timezone.utc).replace(tzinfo=None).replace(microsecond=0)

if zone_id:
    data = gql("daily", """query($z:String!,$s:Date!){viewer{zones(filter:{zoneTag:$z}){
      httpRequests1dGroups(limit:40,filter:{date_geq:$s},orderBy:[date_ASC]){
        dimensions{date}
        sum{requests pageViews bytes cachedRequests threats
            countryMap{clientCountryName requests}
            browserMap{uaBrowserFamily pageViews}
            responseStatusMap{edgeResponseStatus requests}}
        uniq{uniques}}}}}""", {"z": zone_id, "s": d30})
    if data:
        days = data["viewer"]["zones"][0]["httpRequests1dGroups"]
        out["daily"] = [{"date": d["dimensions"]["date"], "requests": d["sum"]["requests"],
                         "pageViews": d["sum"]["pageViews"], "uniques": d["uniq"]["uniques"],
                         "bytes": d["sum"]["bytes"], "threats": d["sum"]["threats"]} for d in days]
        for label, n in (("last7", 7), ("last30", 31)):
            sel = days[-n:]
            countries, browsers = {}, {}
            for d in sel:
                for c in d["sum"]["countryMap"]:
                    countries[c["clientCountryName"]] = countries.get(c["clientCountryName"], 0) + c["requests"]
                for b in d["sum"]["browserMap"]:
                    browsers[b["uaBrowserFamily"]] = browsers.get(b["uaBrowserFamily"], 0) + b["pageViews"]
            out[label] = {
                "days": len(sel),
                "requests": sum(d["sum"]["requests"] for d in sel),
                "pageViews": sum(d["sum"]["pageViews"] for d in sel),
                "uniques_sum_of_daily": sum(d["uniq"]["uniques"] for d in sel),
                "countries": sorted(countries.items(), key=lambda x: -x[1])[:10],
                "browsers": sorted(browsers.items(), key=lambda x: -x[1])[:8],
            }

    # Top paths / referrers / hosts: adaptive data, tried over shrinking windows (plan limits vary).
    for hours in (168, 72, 24):
        s = (now - dt.timedelta(hours=hours)).isoformat() + "Z"
        e = now.isoformat() + "Z"
        res = {}
        ok = True
        for dim in ("clientRequestPath", "clientRefererHost", "clientRequestHTTPHost", "clientCountryName"):
            data = gql("adaptive_" + dim, """query($z:String!,$s:Time!,$e:Time!){viewer{zones(filter:{zoneTag:$z}){
              httpRequestsAdaptiveGroups(limit:15,filter:{datetime_geq:$s,datetime_lt:$e,requestSource:"eyeball"},
                orderBy:[count_DESC]){count dimensions{%s}}}}}""" % dim, {"z": zone_id, "s": s, "e": e})
            if data is None:
                if "does not have access to the field" in json.dumps(out["errors"].get("adaptive_" + dim)):
                    continue  # field not on this plan; skip it
                ok = False
                break
            res[dim] = [(g["dimensions"][dim], g["count"]) for g in data["viewer"]["zones"][0]["httpRequestsAdaptiveGroups"]]
        if ok:
            out["top_window_hours"] = hours
            out["top"] = res
            for k in list(out["errors"]):
                if k.startswith("adaptive_"):
                    del out["errors"][k]
            break

if ACCOUNT:
    # Worker request counts per day (all visitors incl. bots), last 30 days.
    for days in (30, 14, 7):
        s = (now - dt.timedelta(days=days)).isoformat() + "Z"
        data = gql("workers", """query($a:String!,$s:Time!,$e:Time!){viewer{accounts(filter:{accountTag:$a}){
          workersInvocationsAdaptive(limit:2000,filter:{datetime_geq:$s,datetime_lt:$e}){
            dimensions{scriptName date status} sum{requests errors}}}}}""",
                   {"a": ACCOUNT, "s": s, "e": now.isoformat() + "Z"})
        if data:
            out["errors"].pop("workers", None)
            out["workers_window_days"] = days
            per = {}
            for g in data["viewer"]["accounts"][0]["workersInvocationsAdaptive"]:
                dm = g["dimensions"]
                w = per.setdefault(dm["scriptName"], {"total": 0, "last7": 0, "errors": 0, "days": {}})
                w["total"] += g["sum"]["requests"]
                w["errors"] += g["sum"]["errors"]
                w["days"][dm["date"]] = w["days"].get(dm["date"], 0) + g["sum"]["requests"]
                if dm["date"] > (today - dt.timedelta(days=7)).isoformat():
                    w["last7"] += g["sum"]["requests"]
            out["workers"] = per
            break

if ACCOUNT:
    # Cloudflare Web Analytics (real browsers running the beacon; bots mostly excluded).
    s = (now - dt.timedelta(days=7)).isoformat() + "Z"
    rum = {}
    for dim in ("requestPath", "refererHost", "countryName", "deviceType", "requestHost"):
        data = gql("rum_" + dim, """query($a:String!,$s:Time!,$e:Time!){viewer{accounts(filter:{accountTag:$a}){
          rumPageloadEventsAdaptiveGroups(limit:15,filter:{datetime_geq:$s,datetime_lt:$e},orderBy:[count_DESC]){
            count sum{visits} dimensions{%s}}}}}""" % dim, {"a": ACCOUNT, "s": s, "e": now.isoformat() + "Z"})
        if data:
            rum[dim] = [(g["dimensions"][dim], g["count"], g["sum"]["visits"])
                        for g in data["viewer"]["accounts"][0]["rumPageloadEventsAdaptiveGroups"]]
    data = gql("rum_daily", """query($a:String!,$s:Time!,$e:Time!){viewer{accounts(filter:{accountTag:$a}){
      rumPageloadEventsAdaptiveGroups(limit:100,filter:{datetime_geq:$s,datetime_lt:$e},orderBy:[date_ASC]){
        count sum{visits} dimensions{date}}}}}""", {"a": ACCOUNT, "s": s, "e": now.isoformat() + "Z"})
    if data:
        rum["daily"] = [(g["dimensions"]["date"], g["count"], g["sum"]["visits"])
                        for g in data["viewer"]["accounts"][0]["rumPageloadEventsAdaptiveGroups"]]
    out["web_analytics_last7"] = rum

json.dump(out, open("traffic.json", "w"), indent=1)
print(json.dumps({k: out.get(k) for k in ("token_status", "daily", "last7", "last30", "top_window_hours", "top", "workers_window_days", "workers", "web_analytics_last7")}))
print("errors:", json.dumps(out["errors"])[:3000])
