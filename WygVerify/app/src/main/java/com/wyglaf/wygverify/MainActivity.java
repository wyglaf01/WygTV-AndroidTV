package com.wyglaf.wygverify;

import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.graphics.Color;
import android.widget.*;
import android.text.InputType;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;

public class MainActivity extends Activity {
    private LinearLayout panel;
    private EditText provider, links, loginName, loginPassword, accountJson, endpoint, token;
    private Spinner rowSelect;
    private Button authenticate, checkLogin;
    private TextView result, notice;
    private final ArrayList<Row> rows = new ArrayList<>();
    private String pendingReport;
    private static final int SAVE = 400;
    private static final int BRONZE = 0xffdeb377;
    private static class Row {
        String raw, host="Unknown", port="Unknown", type="Unknown", output="Unknown", user="", pass="", state="Invalid format";
        Account account;
        XtreamLink xtream;
        String provider;
    }
    private static class Account {
        String authentication="Unknown", status="Unknown", source, expiry="Unknown", imported;
        long max=-1, active=-1, expires=-1;
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20), dp(44), dp(20), dp(40));
        panel.setBackgroundColor(0xff08174f);
        scroll.addView(panel);
        setContentView(scroll);
        heading("WygVerify");
        text("Add one known provider at a time. Nothing is imported from WygTV.");
        provider=field("Provider label (optional)",false);
        links = field("Paste one M3U link or enter the provider server URL",true);
        loginName=field("Username (optional if already in link)",false);
        loginPassword=field("Password (optional if already in link)",false);
        loginPassword.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        heading("Account response (optional)");
        text("For account status, connection limits and expiration, paste the JSON response from a provider or player you’re authorized to use.");
        accountJson=field("Paste account response JSON",true);
        button("Add or update provider",this::inspect);
        heading("Check one authorized account");
        text("Select a provider, then use its documented HTTPS account endpoint and an access token issued for that endpoint. A playlist password is not an access token.");
        rowSelect=new Spinner(this);
        panel.addView(rowSelect,new LinearLayout.LayoutParams(-1,dp(46)));
        endpoint=field("Documented HTTPS account endpoint",false);
        token=field("Provider-issued access token",false);
        token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        checkLogin=button("Check selected Xtream login (HTTPS)",this::retrieveLogin);
        authenticate=button("Check selected account with access token",this::retrieve);
        notice=text("");
        heading("Results");
        result=text("No link inspected.");
        result.setTextIsSelectable(true);
        button("Copy results",()->{
            if(rows.isEmpty()){message("Inspect links first.");return;}
            ((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("WygVerify private results",report()));
            message("Copied. Contains plaintext credentials.");
        });
        button("Save results (.txt)",()->{
            if(rows.isEmpty()){message("Inspect links first.");return;}
            pendingReport=report();
            Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain").putExtra(Intent.EXTRA_TITLE,"wygverify-results.txt");
            try{startActivityForResult(i,SAVE);}catch(ActivityNotFoundException ex){pendingReport=null;message("No document picker. Use Copy results instead.");}
        });
        button("Clear all",()->{
            rows.clear();provider.setText("");links.setText("");loginName.setText("");loginPassword.setText("");accountJson.setText("");endpoint.setText("");token.setText("");pendingReport=null;render();message("Cleared.");
        });
        render();
    }
    private int dp(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private TextView text(String s){TextView t=new TextView(this);t.setText(s);t.setTextSize(16);t.setTextColor(Color.WHITE);t.setPadding(0,dp(5),0,dp(9));panel.addView(t);return t;}
    private void heading(String s){TextView t=text(s);t.setTextSize(24);t.setTextColor(BRONZE);}
    private EditText field(String hint,boolean multi){EditText e=new EditText(this);e.setHint(hint);e.setHintTextColor(0xffbcc5d9);e.setTextColor(Color.WHITE);e.setSaveEnabled(false);e.setSingleLine(!multi);e.setInputType(InputType.TYPE_CLASS_TEXT | (multi?InputType.TYPE_TEXT_FLAG_MULTI_LINE:0) | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);if(multi)e.setMinLines(3);panel.addView(e,new LinearLayout.LayoutParams(-1,-2));return e;}
    private Button button(String label,Runnable action){Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextColor(Color.WHITE);b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff785022));b.setOnClickListener(v->action.run());LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(7);panel.addView(b,lp);return b;}
    private void message(String s){notice.setText(s);}
    private static boolean validHttp(URI uri){return uri.getHost()!=null&&("http".equalsIgnoreCase(uri.getScheme())||"https".equalsIgnoreCase(uri.getScheme()))&&(uri.getPort()==-1||(uri.getPort()>0&&uri.getPort()<=65535));}
    private void inspect(){
        String line=links.getText().toString().trim();
        if(line.isEmpty()||line.length()>16384||line.indexOf('\n')>=0||line.indexOf('\r')>=0){
            render();message("Paste one playlist URL.");return;
        }
        Row row=new Row();row.raw=line;
        row.provider=provider.getText().toString().trim();
        if(row.provider.length()>64){message("Use a provider label of 64 characters or less.");return;}
        try{
            URI uri=new URI(line);
            if(!validHttp(uri)||uri.getRawUserInfo()!=null)throw new IllegalArgumentException();
            row.host=uri.getHost();
            row.port=String.valueOf(uri.getPort()==-1?("https".equalsIgnoreCase(uri.getScheme())?443:80):uri.getPort());
            row.xtream=parseXtreamLink(uri);
            String user=loginName.getText().toString(), pass=loginPassword.getText().toString();
            if(!user.isEmpty()||!pass.isEmpty()){
                if(user.trim().isEmpty()||pass.trim().isEmpty()||uri.getRawFragment()!=null||uri.getRawQuery()!=null||uri.getRawPath()==null||uri.getRawPath().endsWith("/get.php")){
                    render();message("For a separate username and password, enter the base server URL without a query, and fill in both fields.");return;
                }
                String prefix=uri.getRawPath().replaceAll("/+$","");
                row.xtream=new XtreamLink(uri.getScheme()+"://"+uri.getRawAuthority()+prefix,user,pass,"m3u_plus");
            }
            if(row.xtream==null){render();message("Paste an Xtream playlist link, or use a base server URL with the username and password fields.");return;}
            row.user=row.xtream.username;row.pass=row.xtream.password;row.type=row.xtream.type;
            row.output=clean(Uri.parse(line).getQueryParameter("output"));
            row.state="Converted locally; no server sign-in performed";
        }catch(Exception e){render();message("Enter a valid HTTP or HTTPS playlist link.");return;}
        if(row.provider.isEmpty())row.provider=row.host;
        int idx=-1;
        for(int i=0;i<rows.size();i++){
            Row prior=rows.get(i);
            if(prior.xtream.server.equals(row.xtream.server)&&prior.user.equals(row.user)){idx=i;row.account=prior.account;break;}
        }
        if(idx<0){
            if(rows.size()>=25){message("Limit: 25 accounts per session. Save and clear the current results first.");return;}
            idx=rows.size();rows.add(row);
        }else rows.set(idx,row);
        render();
        rowSelect.setSelection(idx);
        provider.setText("");links.setText("");loginName.setText("");loginPassword.setText("");
        String response=accountJson.getText().toString().trim();
        if(response.isEmpty()){render();message("Converted. Add a provider account response to see subscription details.");return;}
        try{
            if(response.length()>1024*1024)throw new IllegalArgumentException();
            JSONObject root=new JSONObject(response);
            JSONObject user=root.optJSONObject("user_info");
            if(user==null)throw new IllegalArgumentException();
            String statedName=user.optString("username","");
            if(!statedName.isEmpty()&&!statedName.equals(row.user)){
                render();message("Account response username does not match the playlist. No account details imported.");return;
            }
            row.account=parseAccount(root,"Imported account response; not independently verified");
            accountJson.setText("");
            render();message("Converted. Account details are from the imported response.");
        }catch(Exception e){render();message("Converted, but the account JSON is invalid. Paste a response containing user_info.");}
    }
    static final class XtreamLink {
        final String server, username, password, type;
        XtreamLink(String server,String username,String password,String type){
            this.server=server;this.username=username;this.password=password;this.type=type;
        }
    }
    static XtreamLink parseXtreamLink(URI uri){
        if(!validHttp(uri)||uri.getRawUserInfo()!=null||uri.getRawFragment()!=null||
                uri.getRawPath()==null||!uri.getRawPath().endsWith("/get.php")||uri.getRawQuery()==null)return null;
        Map<String,String> fields=new HashMap<>();
        try{
            for(String pair:uri.getRawQuery().split("&")){
                int eq=pair.indexOf('=');
                if(eq<0)continue;
                String key=URLDecoder.decode(pair.substring(0,eq),"UTF-8");
                if(!key.equals("username")&&!key.equals("password")&&!key.equals("type"))continue;
                String value=URLDecoder.decode(pair.substring(eq+1),"UTF-8");
                if(value.isEmpty()||value.trim().isEmpty()||value.matches("(?s).*\\p{Cntrl}.*")||fields.containsKey(key))return null;
                fields.put(key,value);
            }
            String user=fields.get("username"),pass=fields.get("password"),type=fields.get("type");
            if(user==null||pass==null||(!"m3u_plus".equals(type)&&!"m3u".equals(type)))return null;
            String prefix=uri.getRawPath().substring(0,uri.getRawPath().length()-"/get.php".length());
            return new XtreamLink(uri.getScheme()+"://"+uri.getRawAuthority()+prefix,user,pass,type);
        }catch(IllegalArgumentException|UnsupportedEncodingException e){return null;}
    }
    private static String clean(String s){return s==null||s.isEmpty()?"Unknown":s.replaceAll("[\\p{Cntrl}]"," ");}
    private static long number(JSONObject o,String key){String val=o.optString(key,"");try{return val.matches("\\d+")?Long.parseLong(val):-1;}catch(Exception e){return -1;}}
    private static Account parseAccount(JSONObject root,String source)throws Exception{
        JSONObject o=root.optJSONObject("user_info");if(o==null)throw new Exception();
        Account a=new Account();a.source=source;a.imported=utc(System.currentTimeMillis());String auth=o.optString("auth","");
        if(auth.equals("1")||auth.equals("true"))a.authentication="Accepted";else if(auth.equals("0")||auth.equals("false"))a.authentication="Rejected";
        String st=o.optString("status","").toLowerCase(Locale.ROOT);
        if(Arrays.asList("active","expired","disabled","banned","trial").contains(st))a.status=st;
        a.max=number(o,"max_connections");a.active=number(o,"active_cons");
        long exp=number(o,"exp_date");if(exp>0&&exp<253402300800L){a.expires=exp*1000;a.expiry=utc(a.expires);}
        return a;
    }
    private static String utc(long ms){SimpleDateFormat f=new SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'",Locale.ROOT);f.setTimeZone(TimeZone.getTimeZone("UTC"));return f.format(new Date(ms));}
    private void render(){
        int selected=rowSelect.getSelectedItemPosition();
        ArrayAdapter<String> list=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item);
        list.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        if(rows.isEmpty())list.add("No provider added");
        for(int i=0;i<rows.size();i++)list.add((i+1)+". "+rows.get(i).provider);
        rowSelect.setAdapter(list);rowSelect.setSelection(Math.max(0,Math.min(selected,list.getCount()-1)));
        StringBuilder b=new StringBuilder();
        for(Row r:rows){
            Account a=r.account;
            b.append(r.provider).append('\n');
            if(a==null)b.append("No account response. Expiration and connections unknown.\n\n");
            else b.append("Login: ").append(a.authentication).append(" · Status: ").append(a.status).append(" · ").append(a.source).append("\nExpires: ").append(a.expiry)
                .append("\nDays remaining: ").append(days(a))
                .append("\nMost simultaneous connections: ").append(numeric(a.max))
                .append(" · In use: ").append(numeric(a.active)).append("\n\n");
        }
        result.setText(rows.isEmpty()?"No provider added.":b.toString());
    }
    private static String days(Account a){return a.expires<0?"Unknown":Long.toString(Math.max(0,(long)Math.ceil((a.expires-System.currentTimeMillis())/86400000.0)));}
    private Row selected(){int i=rowSelect.getSelectedItemPosition();return i<0||i>=rows.size()?null:rows.get(i);}
    private void retrieveLogin(){
        Row row=selected();
        if(row==null){message("Add and select a provider first.");return;}
        final URI target;
        try{
            URI origin=new URI(row.xtream.server);
            if(!"https".equalsIgnoreCase(origin.getScheme())||!validHttp(origin)||origin.getRawUserInfo()!=null
                    ||origin.getRawQuery()!=null||origin.getRawFragment()!=null){
                message("Login checking requires your provider’s HTTPS server URL. HTTP links can be converted but not checked.");return;
            }
            String path=origin.getRawPath();
            if(path==null||!origin.normalize().equals(origin))throw new IllegalArgumentException();
            target=new URI(origin.toASCIIString()+"/player_api.php?username="+URLEncoder.encode(row.user,"UTF-8")+"&password="+URLEncoder.encode(row.pass,"UTF-8"));
            if(!origin.getRawAuthority().equals(target.getRawAuthority()))throw new IllegalArgumentException();
        }catch(Exception e){message("The selected account does not have a valid Xtream HTTPS server URL.");return;}
        new android.app.AlertDialog.Builder(this).setTitle("Verify "+row.provider+"?")
            .setMessage("Send this account’s login once to "+target.getRawAuthority()+" over HTTPS? Only check an account you control. Redirects are not followed.")
            .setNegativeButton("Cancel",null).setPositiveButton("Verify",(d,w)->{
                checkLogin.setEnabled(false);authenticate.setEnabled(false);message("Checking one account…");
                new Thread(()->{
                    Account a=null;String detail;javax.net.ssl.HttpsURLConnection c=null;
                    try{
                        c=(javax.net.ssl.HttpsURLConnection)target.toURL().openConnection();
                        c.setInstanceFollowRedirects(false);c.setConnectTimeout(10000);c.setReadTimeout(10000);c.setUseCaches(false);
                        c.setRequestProperty("Accept","application/json");
                        int code=c.getResponseCode();
                        if(code!=200)detail="Provider returned HTTP "+code+". Account details were not verified.";
                        else{
                            ByteArrayOutputStream out=new ByteArrayOutputStream();
                            try(InputStream in=c.getInputStream()){
                                byte[] buf=new byte[8192];int n;
                                while((n=in.read(buf))!=-1){if(out.size()+n>1024*1024)throw new IOException();out.write(buf,0,n);}
                            }
                            JSONObject response=new JSONObject(out.toString("UTF-8"));
                            JSONObject user=response.optJSONObject("user_info");
                            if(user==null)throw new IOException();
                            String name=user.optString("username","");
                            if(!name.isEmpty()&&!name.equals(row.user))detail="Response username does not match the selected account.";
                            else{a=parseAccount(response,"Xtream HTTPS account response");detail="Account response received. Save results to keep a copy.";}
                        }
                    }catch(Exception e){detail="Could not verify the login or read a response from this HTTPS endpoint.";}finally{if(c!=null)c.disconnect();}
                    final Account got=a;final String text=detail;
                    runOnUiThread(()->{checkLogin.setEnabled(true);authenticate.setEnabled(true);if(!rows.contains(row))return;if(got!=null)row.account=got;render();message(text);});
                }).start();
            }).show();
    }
    private void retrieve(){
        Row row=selected();
        if(row==null){message("Add and select a provider first.");return;}
        final String url=endpoint.getText().toString().trim(),key=token.getText().toString().trim();
        final URI uri;
        try{
            uri=new URI(url);
            if(!"https".equalsIgnoreCase(uri.getScheme())||!validHttp(uri)||uri.getRawUserInfo()!=null||uri.getRawQuery()!=null||uri.getRawFragment()!=null||key.isEmpty()||key.length()>8192||key.matches("(?s).*\\s.*"))throw new IllegalArgumentException();
        }catch(Exception e){message("Enter a documented HTTPS account endpoint without a query, and its access token.");return;}
        new android.app.AlertDialog.Builder(this).setTitle("Check "+row.provider+"?")
            .setMessage("Send the access token once to "+uri.getRawAuthority()+"? Continue only if this is the provider’s documented endpoint. Playlist passwords are never sent.")
            .setNegativeButton("Cancel",null).setPositiveButton("Check",(d,w)->{
                token.setText("");authenticate.setEnabled(false);checkLogin.setEnabled(false);message("Checking one account…");
                new Thread(()->{
                    Account a=null;String detail;javax.net.ssl.HttpsURLConnection c=null;
                    try{
                        c=(javax.net.ssl.HttpsURLConnection)uri.toURL().openConnection();
                        c.setInstanceFollowRedirects(false);c.setConnectTimeout(10000);c.setReadTimeout(10000);c.setUseCaches(false);
                        c.setRequestProperty("Authorization","Bearer "+key);c.setRequestProperty("Accept","application/json");
                        int code=c.getResponseCode();
                        if(code!=200)detail="Provider returned HTTP "+code+". No new account details.";
                        else{
                            ByteArrayOutputStream out=new ByteArrayOutputStream();
                            try(InputStream in=c.getInputStream()){
                                byte[] buf=new byte[8192];int n;
                                while((n=in.read(buf))!=-1){if(out.size()+n>1024*1024)throw new IOException();out.write(buf,0,n);}
                            }
                            JSONObject response=new JSONObject(out.toString("UTF-8"));
                            JSONObject user=response.optJSONObject("user_info");
                            if(user==null)throw new IOException();
                            String name=user.optString("username","");
                            if(!name.isEmpty()&&!name.equals(row.user))detail="Response username does not match the selected playlist.";
                            else{a=parseAccount(response,"HTTPS provider response");detail="Provider response received.";}
                        }
                    }catch(Exception e){detail="Could not read an account response from this endpoint.";}finally{if(c!=null)c.disconnect();}
                    final Account got=a;final String text=detail;
                    runOnUiThread(()->{authenticate.setEnabled(true);checkLogin.setEnabled(true);if(!rows.contains(row))return;if(got!=null)row.account=got;render();message(text);});
                }).start();
            }).show();
    }
    private static String numeric(long v){return v<0?"Unknown":Long.toString(v);}
    private String report(){
        StringBuilder b=new StringBuilder("WYGVERIFY IPTV REPORT\nGenerated: "+utc(System.currentTimeMillis())+"\nPRIVATE: plaintext credentials included.\n");
        for(int i=0;i<rows.size();i++){Row r=rows.get(i);Account a=r.account;b.append("\n--------------------\nResult ").append(i+1).append(" · ").append(r.provider).append("\nURL: ").append(r.raw).append("\nServer: ").append(r.host).append("\nPort: ").append(r.port).append("\nUsername: ").append(r.user).append("\nPassword: ").append(r.pass).append("\nFormat: ").append(r.type).append("\nOutput: ").append(r.output).append("\nLink: ").append(r.state);
            if(r.xtream!=null)b.append("\nXtream server URL: ").append(r.xtream.server);
            b.append("\nAccount source: ").append(a==null?"Not supplied":a.source).append("\nAuthentication reported: ").append(a==null?"Unverified":a.authentication).append("\nAccount status: ").append(a==null?"Unverified":a.status).append("\nMaximum connections: ").append(a==null?"Unknown":numeric(a.max)).append("\nActive connections: ").append(a==null?"Unknown":numeric(a.active)).append("\nExpiration: ").append(a==null?"Unknown":a.expiry).append("\nDays remaining: ").append(a==null||a.expires<0?"Unknown":Long.toString(Math.max(0,(long)Math.ceil((a.expires-System.currentTimeMillis())/86400000.0)))).append("\nResponse processed: ").append(a==null?"Unknown":a.imported).append("\n");
        }return b.toString();
    }
    @Override protected void onActivityResult(int request,int code,Intent data){super.onActivityResult(request,code,data);if(request==SAVE){String snapshot=pendingReport;pendingReport=null;if(code==RESULT_OK&&data!=null&&snapshot!=null){try(OutputStream out=getContentResolver().openOutputStream(data.getData())){if(out==null)throw new IOException();out.write(snapshot.getBytes(StandardCharsets.UTF_8));message("Private report saved.");}catch(Exception e){message("Could not save report.");}}}}
}
