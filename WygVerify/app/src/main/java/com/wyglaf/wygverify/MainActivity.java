package com.wyglaf.wygverify;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.ActivityNotFoundException;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.widget.*;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;

public class MainActivity extends Activity {
    private static final int SAVE=400, MAX_RESPONSE=1024*1024;
    private LinearLayout panel;
    private EditText server,user,password;
    private TextView notice,result;
    private Button check,save;
    private volatile HttpURLConnection inFlight;
    private volatile int requestNumber;
    private String report,pending;
    private static class Account {
        String authentication="Unknown", status="Unknown", source, expiry="Unknown", imported;
        long max=-1, active=-1, expires=-1;
    }
    private static class Login {
        final URI target;
        final String server,username;
        Login(URI target,String server,String username){this.target=target;this.server=server;this.username=username;}
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        ScrollView scroll=new ScrollView(this);
        scroll.setFillViewport(true);
        panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20),dp(44),dp(20),dp(36));
        panel.setBackgroundColor(0xff08174f);
        scroll.addView(panel);
        setContentView(scroll);
        TextView title=text("WygVerify");title.setTextColor(0xffdeb377);title.setTextSize(28);
        server=field("Server URL or Xtream playlist link",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        user=field("Username",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        password=field("Password",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        check=button("Check account",this::begin);
        notice=text("");
        result=text("Enter your server and login to check an account.");
        result.setTextIsSelectable(true);
        save=button("Save results (.txt)",this::saveReport);save.setEnabled(false);
        button("Log out",this::logout);
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView text(String s){
        TextView t=new TextView(this); t.setText(s);t.setTextSize(16);t.setTextColor(Color.WHITE);
        t.setPadding(0,dp(6),0,dp(9));panel.addView(t);return t;
    }
    private EditText field(String hint,int type){
        EditText e=new EditText(this);e.setSingleLine(true);e.setInputType(type);e.setHint(hint);
        e.setHintTextColor(0xffbcc5d9);e.setTextColor(Color.WHITE);e.setSaveEnabled(false);
        if(android.os.Build.VERSION.SDK_INT>=26)e.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        panel.addView(e,new LinearLayout.LayoutParams(-1,-2));return e;
    }
    private Button button(String label,Runnable action){
        Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextColor(Color.WHITE);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff785022));
        b.setOnClickListener(v->action.run());panel.addView(b,new LinearLayout.LayoutParams(-1,-2));return b;
    }
    static Login makeLogin(String address,String username,String pass)throws Exception{
        if(address.length()>16384||username.length()>2048||pass.length()>2048)throw new IllegalArgumentException();
        if(!address.contains("://")){
            // Bare port 80 is an explicit HTTP port; otherwise try only the default secure scheme.
            address=(address.matches("[^/]+:80(?:/.*)?")?"http://":"https://")+address;
        }
        URI uri=new URI(address);
        String scheme=uri.getScheme()==null?"":uri.getScheme().toLowerCase(Locale.ROOT);
        if(!scheme.equals("http")&&!scheme.equals("https")||uri.getHost()==null||uri.getRawUserInfo()!=null
                ||uri.getRawFragment()!=null||uri.getPort()==0||uri.getPort()>65535||!uri.normalize().equals(uri))throw new IllegalArgumentException();
        String path=uri.getRawPath();
        if(path==null)path="";
        path=path.replaceAll("/+$","");
        if(path.endsWith("/get.php")||path.endsWith("/player_api.php")){
            Map<String,String> values=new HashMap<>();
            if(uri.getRawQuery()!=null)for(String pair:uri.getRawQuery().split("&")){
                int eq=pair.indexOf('=');
                if(eq<0)continue;
                String key=URLDecoder.decode(pair.substring(0,eq),"UTF-8");
                if(!key.equals("username")&&!key.equals("password"))continue;
                if(values.containsKey(key))throw new IllegalArgumentException();
                values.put(key,URLDecoder.decode(pair.substring(eq+1),"UTF-8"));
            }
            if(username.isEmpty()&&pass.isEmpty()){
                username=values.containsKey("username")?values.get("username"):"";pass=values.containsKey("password")?values.get("password"):"";
            }
            path=path.substring(0,path.lastIndexOf('/'));
        }else if(uri.getRawQuery()!=null)throw new IllegalArgumentException();
        if(username.trim().isEmpty()||pass.trim().isEmpty()||username.matches("(?s).*\\p{Cntrl}.*")||pass.matches("(?s).*\\p{Cntrl}.*"))throw new IllegalArgumentException();
        String base=scheme+"://"+uri.getRawAuthority()+path;
        URI target=new URI(base+"/player_api.php?username="+URLEncoder.encode(username,"UTF-8")+"&password="+URLEncoder.encode(pass,"UTF-8"));
        if(!uri.getRawAuthority().equals(target.getRawAuthority()))throw new IllegalArgumentException();
        return new Login(target,base,username);
    }
    private void begin(){
        final Login login;
        try{
            String address=server.getText().toString().trim();
            if(address.isEmpty())throw new IllegalArgumentException();
            login=makeLogin(address,user.getText().toString(),password.getText().toString());
        }catch(Exception ex){notice.setText("Enter the server URL, username, and password, or paste a complete Xtream playlist link.");return;}
        server.setText(login.server);password.setText("");
        report=null;save.setEnabled(false);check.setEnabled(false);notice.setText("Checking account…");result.setText("");
        final int run=++requestNumber;
        new Thread(()->{
            String details=null,message;
            HttpURLConnection c=null;
            try{
                c=(HttpURLConnection)login.target.toURL().openConnection();
                c.setInstanceFollowRedirects(false);c.setUseCaches(false);c.setConnectTimeout(10000);c.setReadTimeout(10000);
                c.setRequestProperty("Accept","application/json");inFlight=c;
                if(run!=requestNumber)return;
                int status=c.getResponseCode();
                if(status==401||status==403)message="The server rejected the login (HTTP "+status+").";
                else if(status>=300&&status<400)message="The server redirected the request. Enter the provider’s direct server address.";
                else if(status!=200)message="Server returned HTTP "+status+". No account data received.";
                else{
                    ByteArrayOutputStream out=new ByteArrayOutputStream();
                    try(InputStream in=c.getInputStream()){
                        byte[] buf=new byte[8192];int n;
                        while((n=in.read(buf))!=-1){if(out.size()+n>MAX_RESPONSE)throw new IOException();out.write(buf,0,n);}
                    }
                    JSONObject response=new JSONObject(out.toString("UTF-8"));
                    JSONObject info=response.optJSONObject("user_info");
                    if(info==null)throw new org.json.JSONException("No user_info");
                    String returned=info.optString("username","");
                    if(!returned.isEmpty()&&!returned.equals(login.username))message="The server returned details for a different account.";
                    else{
                        Account a=parseAccount(response,"Server response");
                        details="Server: "+login.server+"\nChecked: "+a.imported+"\nLogin: "+a.authentication+
                            "\nAccount status: "+a.status+"\nExpiration: "+a.expiry+"\nTime left: "+timeLeft(a.expires)+
                            "\nMaximum connections: "+numberText(a.max)+"\nConnections in use: "+numberText(a.active);
                        message="Account response received.";
                    }
                }
            }catch(java.net.SocketTimeoutException ex){message="The server did not respond in time.";}
            catch(org.json.JSONException ex){message="The server returned no readable Xtream account information.";}
            catch(Exception ex){message="Could not connect to the server. Check the address, port, and network.";}
            finally{if(c!=null)c.disconnect();if(inFlight==c)inFlight=null;}
            final String got=details,msg=message;
            runOnUiThread(()->{if(run!=requestNumber||isFinishing())return;check.setEnabled(true);report=got;notice.setText(msg);result.setText(got==null?"No account results.":got);save.setEnabled(got!=null);});
        }).start();
    }
    private static String numberText(long n){return n<0?"Not provided":Long.toString(n);}
    private static String timeLeft(long expires){
        if(expires<0)return "Not provided";
        long seconds=Math.max(0,(expires-System.currentTimeMillis())/1000);
        return seconds==0?"Expired":(seconds/86400)+"d "+((seconds/3600)%24)+"h "+((seconds/60)%60)+"m";
    }
    private void logout(){
        requestNumber++;
        HttpURLConnection c=inFlight;if(c!=null)c.disconnect();
        server.setText("");user.setText("");password.setText("");report=null;pending=null;save.setEnabled(false);
        check.setEnabled(true);result.setText("");notice.setText("Login and results cleared.");
    }
    private void saveReport(){
        if(report==null)return;pending=report;
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain").putExtra(Intent.EXTRA_TITLE,"wygverify-results.txt");
        try{startActivityForResult(i,SAVE);}catch(ActivityNotFoundException ex){pending=null;notice.setText("No file picker is available.");}
    }
    @Override protected void onActivityResult(int request,int code,Intent data){
        super.onActivityResult(request,code,data);
        if(request!=SAVE)return;
        String snapshot=pending;pending=null;
        if(code==RESULT_OK&&data!=null&&data.getData()!=null&&snapshot!=null){
            try(OutputStream out=getContentResolver().openOutputStream(data.getData())){
                if(out==null)throw new IOException();out.write(snapshot.getBytes(StandardCharsets.UTF_8));notice.setText("Results saved.");
            }catch(Exception ex){notice.setText("Could not save results.");}
        }
    }
    @Override protected void onDestroy(){
        requestNumber++;HttpURLConnection c=inFlight;if(c!=null)c.disconnect();super.onDestroy();
    }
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
}
