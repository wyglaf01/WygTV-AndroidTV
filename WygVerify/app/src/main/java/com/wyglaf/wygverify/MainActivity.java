package com.wyglaf.wygverify;

import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.graphics.Color;
import android.view.View;
import android.widget.*;
import android.text.InputType;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;

public class MainActivity extends Activity {
    private LinearLayout panel;
    private EditText links, server, username, password, accountJson, endpoint, token;
    private Spinner format, rowSelect;
    private TextView result, notice;
    private Button authenticate;
    private final ArrayList<Row> rows = new ArrayList<>();
    private int generation = 0;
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
        text("Independent IPTV playlist inspection and authorized account reports. Credentials are visible in local results and exported files. Keep them private.");
        heading("Xtream Codes data entry");
        server = field("Server URL (http:// or https://, optional port)",false);
        username = field("Username",false);
        password = field("Password",false);
        password.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        format = spinner(new String[]{"m3u_plus","m3u"});
        button("Add Xtream playlist link",this::addXtream);
        heading("M3U playlist links");
        text("An Xtream-style link fills the server, username, password and playlist format. It does not sign in or verify the subscription.");
        links = field("Paste one playlist URL per line",true);
        button("Inspect links",this::inspect);
        heading("Account information");
        text("Choose a numbered inspected link. Import the JSON user_info response from your authorized player, or retrieve your own account profile through a provider-issued HTTPS access token. No bulk sign-in or password testing.");
        rowSelect=spinner(new String[]{"Inspect links first"});
        button("Use selected link as Xtream",()->{
            Row row=selected();
            if(row==null||row.xtream==null){message("Select a get.php playlist link with Xtream credentials.");return;}
            fillXtream(row.xtream);
            message("Xtream fields filled. Account not verified.");
        });
        accountJson=field("Paste player account response JSON",true);
        button("Import account response",this::importAccount);
        heading("Authorized provider profile");
        text("Use only a provider's HTTPS account/profile endpoint designed for Bearer-token authorization. This is not an Xtream username/password sign-in endpoint.");
        endpoint=field("Provider HTTPS profile endpoint",false);
        token=field("Provider-issued access token",false);
        token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        authenticate=button("Retrieve one authorized account",this::retrieve);
        notice=text("");
        heading("Verification results");
        result=text("No links inspected.");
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
            generation++;rows.clear(); links.setText("");server.setText("");username.setText("");password.setText("");accountJson.setText("");endpoint.setText("");token.setText("");pendingReport=null;render();message("Cleared.");
        });
    }
    private int dp(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private TextView text(String s){TextView t=new TextView(this);t.setText(s);t.setTextSize(16);t.setTextColor(Color.WHITE);t.setPadding(0,dp(5),0,dp(9));panel.addView(t);return t;}
    private void heading(String s){TextView t=text(s);t.setTextSize(24);t.setTextColor(BRONZE);}
    private EditText field(String hint,boolean multi){EditText e=new EditText(this);e.setHint(hint);e.setHintTextColor(0xffbcc5d9);e.setTextColor(Color.WHITE);e.setSaveEnabled(false);e.setSingleLine(!multi);e.setInputType(InputType.TYPE_CLASS_TEXT | (multi?InputType.TYPE_TEXT_FLAG_MULTI_LINE:0) | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);if(multi)e.setMinLines(3);panel.addView(e,new LinearLayout.LayoutParams(-1,-2));return e;}
    private Spinner spinner(String[] values){Spinner s=new Spinner(this);s.setAdapter(adapter(values));panel.addView(s,new LinearLayout.LayoutParams(-1,dp(48)));return s;}
    private ArrayAdapter<String> adapter(String[] values){ArrayAdapter<String>a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,values);a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);return a;}
    private Button button(String label,Runnable action){Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextColor(Color.WHITE);b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff785022));b.setOnClickListener(v->action.run());LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(7);panel.addView(b,lp);return b;}
    private void message(String s){notice.setText(s);}
    private void addXtream(){
        try {
            URI base=new URI(server.getText().toString().trim());
            if(!validHttp(base)||base.getUserInfo()!=null||base.getRawQuery()!=null||base.getRawFragment()!=null)throw new Exception();
            String u=username.getText().toString(),p=password.getText().toString();
            if(u.isEmpty()||p.isEmpty())throw new Exception();
            Uri built=Uri.parse(base.toString()).buildUpon().appendPath("get.php").appendQueryParameter("username",u).appendQueryParameter("password",p).appendQueryParameter("type",format.getSelectedItem().toString()).appendQueryParameter("output","mpegts").build();
            String old=links.getText().toString().trim();links.setText(old.isEmpty()?built.toString():old+"\n"+built);
            password.setText("");inspect(false);
        }catch(Exception e){message("Enter a valid server origin, username and password.");}
    }
    private static boolean validHttp(URI uri){return uri.getHost()!=null&&("http".equalsIgnoreCase(uri.getScheme())||"https".equalsIgnoreCase(uri.getScheme()))&&(uri.getPort()==-1||(uri.getPort()>0&&uri.getPort()<=65535));}
    private void inspect(){ inspect(true); }
    private void inspect(boolean prefillSingle){
        generation++;rows.clear();String[] lines=links.getText().toString().split("\\r?\\n");
        LinkedHashSet<String> unique=new LinkedHashSet<>();
        for(String line:lines){String s=line.trim();if(!s.isEmpty())unique.add(s);}
        if(unique.size()>100){render();message("Limit: 100 links per report.");return;}
        for(String line:unique){Row r=new Row();r.raw=line;
            try{URI uri=new URI(line);if(!validHttp(uri))throw new Exception();Uri u=Uri.parse(line);r.host=uri.getHost();r.port=String.valueOf(uri.getPort()==-1?("https".equalsIgnoreCase(uri.getScheme())?443:80):uri.getPort());
                r.type=clean(u.getQueryParameter("type"));if(r.type.equals("Unknown")){String path=uri.getPath().toLowerCase(Locale.ROOT);if(path.endsWith(".m3u8"))r.type="M3U8";else if(path.endsWith(".m3u"))r.type="M3U";}
                r.output=clean(u.getQueryParameter("output"));r.user=clean(u.getQueryParameter("username"));r.pass=clean(u.getQueryParameter("password"));
                r.xtream=parseXtreamLink(uri);
                r.state=(r.xtream==null?"Valid URL format":"Xtream-style M3U detected")+"; account not verified"+("http".equalsIgnoreCase(uri.getScheme())?" (unencrypted HTTP)":"");
            }catch(Exception ignored){}
            rows.add(r);
        }
        render();
        if(prefillSingle && rows.size()==1 && rows.get(0).xtream!=null){
            fillXtream(rows.get(0).xtream);
            message("Xtream fields filled from the M3U link. Account not verified.");
        }else{
            message("Inspected "+rows.size()+" unique link(s); no provider sign-in performed.");
        }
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
    private void fillXtream(XtreamLink link){
        server.setText(link.server);
        username.setText(link.username);
        password.setText(link.password);
        format.setSelection("m3u".equals(link.type)?1:0);
    }
    private static String clean(String s){return s==null||s.isEmpty()?"Unknown":s.replaceAll("[\\p{Cntrl}]"," ");}
    private Row selected(){int i=rowSelect.getSelectedItemPosition();return i<0||i>=rows.size()?null:rows.get(i);}
    private void importAccount(){
        Row r=selected();if(r==null){message("Choose an inspected result first.");return;}
        try{String value=accountJson.getText().toString();if(value.length()>1024*1024)throw new Exception();r.account=parseAccount(new JSONObject(value),"Imported player response; not independently verified");accountJson.setText("");render();message("Account details imported.");}
        catch(Exception e){message("Invalid response. Paste JSON containing user_info.");}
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
    private void retrieve(){
        Row r=selected();if(r==null){message("Choose an inspected result first.");return;}
        final String url=endpoint.getText().toString().trim(), key=token.getText().toString().trim();
        try {URI u=new URI(url);if(!"https".equalsIgnoreCase(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null||u.getRawQuery()!=null||u.getRawFragment()!=null||key.isEmpty()||key.length()>8192||key.matches("(?s).*\\s.*"))throw new Exception();}
        catch(Exception e){message("Enter an HTTPS profile endpoint without query parameters and a valid provider-issued token.");return;}
        new android.app.AlertDialog.Builder(this).setTitle("Retrieve your authorized profile?").setMessage("This sends the access token to "+Uri.parse(url).getHost()+". Only continue if this is your provider's documented account endpoint. No redirects or password-based sign-in are supported.")
          .setNegativeButton("Cancel",null).setPositiveButton("Retrieve",(d,w)->{
            token.setText("");authenticate.setEnabled(false);int gen=generation;message("Retrieving one profile…");
            new Thread(()->{
                Account a=null;String detail;
                HttpsURLConnection c=null;
                try {
                    c=(HttpsURLConnection)new URL(url).openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(10000);c.setReadTimeout(10000);c.setRequestProperty("Authorization","Bearer "+key);c.setRequestProperty("Accept","application/json");c.setUseCaches(false);
                    int code=c.getResponseCode();if(code!=200){detail="Profile request returned HTTP "+code+"; account status unverified.";}
                    else {ByteArrayOutputStream out=new ByteArrayOutputStream();try(InputStream in=c.getInputStream()){byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(out.size()+n>1024*1024)throw new IOException();out.write(buf,0,n);}}
                        a=parseAccount(new JSONObject(out.toString("UTF-8")),"HTTPS provider profile response");detail="Profile response retrieved. Check reported account fields.";}
                }catch(Exception e){detail="Profile could not be retrieved or parsed; account status unverified.";}
                finally{if(c!=null)c.disconnect();}
                final Account got=a;final String msg=detail;
                runOnUiThread(()->{authenticate.setEnabled(true);if(gen!=generation)return;if(got!=null)r.account=got;render();message(msg);});
            }).start();
          }).show();
    }
    private void render(){
        int selected=rowSelect.getSelectedItemPosition();String[] labels=new String[Math.max(1,rows.size())];if(rows.isEmpty())labels[0]="Inspect links first";
        for(int i=0;i<rows.size();i++)labels[i]=(i+1)+". "+rows.get(i).host+" / "+rows.get(i).type;
        rowSelect.setAdapter(adapter(labels));rowSelect.setSelection(Math.max(0,Math.min(selected,labels.length-1)));result.setText(rows.isEmpty()?"No links inspected.":report());
    }
    private static String numeric(long v){return v<0?"Unknown":Long.toString(v);}
    private String report(){
        StringBuilder b=new StringBuilder("WYGVERIFY IPTV REPORT\nGenerated: "+utc(System.currentTimeMillis())+"\nPRIVATE: plaintext credentials included.\n");
        for(int i=0;i<rows.size();i++){Row r=rows.get(i);Account a=r.account;b.append("\n--------------------\nResult ").append(i+1).append("\nURL: ").append(r.raw).append("\nServer: ").append(r.host).append("\nPort: ").append(r.port).append("\nUsername: ").append(r.user).append("\nPassword: ").append(r.pass).append("\nFormat: ").append(r.type).append("\nOutput: ").append(r.output).append("\nLink: ").append(r.state);
            if(r.xtream!=null)b.append("\nXtream server URL: ").append(r.xtream.server);
            b.append("\nAccount source: ").append(a==null?"Not supplied":a.source).append("\nAuthentication: ").append(a==null?"Unverified":a.authentication).append("\nAccount status: ").append(a==null?"Unverified":a.status).append("\nMaximum connections: ").append(a==null?"Unknown":numeric(a.max)).append("\nActive connections: ").append(a==null?"Unknown":numeric(a.active)).append("\nExpiration: ").append(a==null?"Unknown":a.expiry).append("\nDays remaining: ").append(a==null||a.expires<0?"Unknown":Long.toString(Math.max(0,(long)Math.ceil((a.expires-System.currentTimeMillis())/86400000.0)))).append("\nResponse processed: ").append(a==null?"Unknown":a.imported).append("\n");
        }return b.toString();
    }
    @Override protected void onActivityResult(int request,int code,Intent data){super.onActivityResult(request,code,data);if(request==SAVE){String snapshot=pendingReport;pendingReport=null;if(code==RESULT_OK&&data!=null&&snapshot!=null){try(OutputStream out=getContentResolver().openOutputStream(data.getData())){if(out==null)throw new IOException();out.write(snapshot.getBytes(StandardCharsets.UTF_8));message("Private report saved.");}catch(Exception e){message("Could not save report.");}}}}
}
