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
    private EditText links, accountJson;
    private TextView result, notice;
    private final ArrayList<Row> rows = new ArrayList<>();
    private String pendingReport;
    private static final int SAVE = 400;
    private static final int BRONZE = 0xffdeb377;
    private static class Row {
        String raw, host="Unknown", port="Unknown", type="Unknown", output="Unknown", user="", pass="", state="Invalid format";
        Account account;
        XtreamLink xtream;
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
        text("Paste one Xtream-style M3U link. The app extracts the account fields on this device and does not connect to the playlist server.");
        links = field("Paste one M3U playlist link",true);
        heading("Account response (optional)");
        text("For account status, connection limits and expiration, paste the JSON response from a provider or player you’re authorized to use.");
        accountJson=field("Paste account response JSON",true);
        button("Convert and show results",this::inspect);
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
            rows.clear();links.setText("");accountJson.setText("");pendingReport=null;render();message("Cleared.");
        });
    }
    private int dp(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private TextView text(String s){TextView t=new TextView(this);t.setText(s);t.setTextSize(16);t.setTextColor(Color.WHITE);t.setPadding(0,dp(5),0,dp(9));panel.addView(t);return t;}
    private void heading(String s){TextView t=text(s);t.setTextSize(24);t.setTextColor(BRONZE);}
    private EditText field(String hint,boolean multi){EditText e=new EditText(this);e.setHint(hint);e.setHintTextColor(0xffbcc5d9);e.setTextColor(Color.WHITE);e.setSaveEnabled(false);e.setSingleLine(!multi);e.setInputType(InputType.TYPE_CLASS_TEXT | (multi?InputType.TYPE_TEXT_FLAG_MULTI_LINE:0) | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);if(multi)e.setMinLines(3);panel.addView(e,new LinearLayout.LayoutParams(-1,-2));return e;}
    private Button button(String label,Runnable action){Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextColor(Color.WHITE);b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff785022));b.setOnClickListener(v->action.run());LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(7);panel.addView(b,lp);return b;}
    private void message(String s){notice.setText(s);}
    private static boolean validHttp(URI uri){return uri.getHost()!=null&&("http".equalsIgnoreCase(uri.getScheme())||"https".equalsIgnoreCase(uri.getScheme()))&&(uri.getPort()==-1||(uri.getPort()>0&&uri.getPort()<=65535));}
    private void inspect(){
        rows.clear();
        String line=links.getText().toString().trim();
        if(line.isEmpty()||line.length()>16384||line.indexOf('\n')>=0||line.indexOf('\r')>=0){
            render();message("Paste one playlist URL.");return;
        }
        Row row=new Row();row.raw=line;
        try{
            URI uri=new URI(line);
            if(!validHttp(uri)||uri.getRawUserInfo()!=null)throw new IllegalArgumentException();
            row.host=uri.getHost();
            row.port=String.valueOf(uri.getPort()==-1?("https".equalsIgnoreCase(uri.getScheme())?443:80):uri.getPort());
            row.xtream=parseXtreamLink(uri);
            if(row.xtream==null){render();message("This URL does not contain the credentials and format needed for Xtream conversion.");return;}
            row.user=row.xtream.username;row.pass=row.xtream.password;row.type=row.xtream.type;
            row.output=clean(Uri.parse(line).getQueryParameter("output"));
            row.state="Converted locally; no server sign-in performed";
        }catch(Exception e){render();message("Enter a valid HTTP or HTTPS playlist link.");return;}
        rows.add(row);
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
    private void render(){result.setText(rows.isEmpty()?"No link inspected.":report());}
    private static String numeric(long v){return v<0?"Unknown":Long.toString(v);}
    private String report(){
        StringBuilder b=new StringBuilder("WYGVERIFY IPTV REPORT\nGenerated: "+utc(System.currentTimeMillis())+"\nPRIVATE: plaintext credentials included.\n");
        for(int i=0;i<rows.size();i++){Row r=rows.get(i);Account a=r.account;b.append("\n--------------------\nResult ").append(i+1).append("\nURL: ").append(r.raw).append("\nServer: ").append(r.host).append("\nPort: ").append(r.port).append("\nUsername: ").append(r.user).append("\nPassword: ").append(r.pass).append("\nFormat: ").append(r.type).append("\nOutput: ").append(r.output).append("\nLink: ").append(r.state);
            if(r.xtream!=null)b.append("\nXtream server URL: ").append(r.xtream.server);
            b.append("\nAccount source: ").append(a==null?"Not supplied":a.source).append("\nAuthentication reported: ").append(a==null?"Unverified":a.authentication).append("\nAccount status: ").append(a==null?"Unverified":a.status).append("\nMaximum connections: ").append(a==null?"Unknown":numeric(a.max)).append("\nActive connections: ").append(a==null?"Unknown":numeric(a.active)).append("\nExpiration: ").append(a==null?"Unknown":a.expiry).append("\nDays remaining: ").append(a==null||a.expires<0?"Unknown":Long.toString(Math.max(0,(long)Math.ceil((a.expires-System.currentTimeMillis())/86400000.0)))).append("\nResponse processed: ").append(a==null?"Unknown":a.imported).append("\n");
        }return b.toString();
    }
    @Override protected void onActivityResult(int request,int code,Intent data){super.onActivityResult(request,code,data);if(request==SAVE){String snapshot=pendingReport;pendingReport=null;if(code==RESULT_OK&&data!=null&&snapshot!=null){try(OutputStream out=getContentResolver().openOutputStream(data.getData())){if(out==null)throw new IOException();out.write(snapshot.getBytes(StandardCharsets.UTF_8));message("Private report saved.");}catch(Exception e){message("Could not save report.");}}}}
}
