package dev.huecoder.md3agent.probe;

import android.app.Activity;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import android.net.Uri;
import android.content.Intent;
import org.json.*;
import java.io.*;
import java.util.concurrent.*;

public class Probe extends Activity {
    TextView status;
    Button login, device, test, open, logout, check, restart;
    boolean ready, pending, signedIn, resumed, confirmed;
    int attempts;
    String failure="";
    final android.os.Handler timer=new android.os.Handler(android.os.Looper.getMainLooper());
    final Runnable poll=()->{if(!this.closed && resumed && pending)account();};

    void begin(String type){
        if(!ready || pending || signedIn)return;
        pending=true;
        confirmed=false;
        attempts=0;
        failure="";
        login.setEnabled(false);
        device.setEnabled(false);
        restart.setEnabled(false);
        check.setEnabled(false);
        status.setText("Начинаю вход…");
        send(3,"account/login/start",obj("type",type));
    }
    void finishWait(){
        timer.removeCallbacks(poll);
        stopService(new Intent(this,LoginWait.class));
        loginId="";
        pending=false;
        open.setVisibility(View.GONE);
        open.setOnClickListener(null);
        restart.setEnabled(true);
        check.setEnabled(ready);
    }
    @Override protected void onResume(){
        super.onResume();
        resumed=true;
        if(ready && !signedIn && !loginId.isEmpty()){
            timer.removeCallbacks(poll);
            account();
        }
    }
    @Override protected void onPause(){
        resumed=false;
        timer.removeCallbacks(poll);
        super.onPause();
    }
    final ExecutorService worker = Executors.newSingleThreadExecutor();
    volatile Process child;
    volatile boolean closed;
    volatile Relay relay;
    int roots;
    PrintWriter out;
    String loginId="", thread="", answer="";
    LinearLayout layout;

    Button button(String text, Runnable task) {
        Button b=new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(v -> task.run());
        layout.addView(b);
        return b;
    }
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        layout=new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(24*getResources().getDisplayMetrics().density);
        layout.setPadding(pad,pad*3,pad,pad);
        TextView title=new TextView(this);
        title.setText("MD3  /  ChatGPT 0.3");
        title.setTextSize(26);
        layout.addView(title);
        status=new TextView(this);
        status.setTextSize(18);
        status.setPadding(0,pad,0,pad);
        status.setText("Запускаю Codex на телефоне…");
        layout.addView(status);
        login=button("Войти через браузер без кода",()->begin("chatgpt"));
        device=button("Запасной вход по коду",()->begin("chatgptDeviceCode"));
        login.setEnabled(false);
        device.setEnabled(false);
        check=button("Проверить вход без нового кода",()->{
            attempts=0;
            account();
        });
        check.setEnabled(false);
        open=button("Открыть сайт OpenAI",()->{});
        open.setVisibility(View.GONE);
        test=button("Отправить один тестовый запрос",()->{
            test.setEnabled(false);
            status.setText("Ожидаю ответ…");
            send(4,"thread/start",obj("ephemeral",true,"sandbox","read-only","approvalPolicy","never"));
        });
        test.setEnabled(false);
        logout=button("Выйти из ChatGPT",()->send(6,"account/logout",obj()));
        logout.setVisibility(View.GONE);
        restart=button("Перезапустить",this::recreate);
        button("Отменить ожидание",()->{
            if(!pending)return;
            if(!loginId.isEmpty())send(7,"account/login/cancel",obj("loginId",loginId));
            else {recreate();return;}
            finishWait();
            account();
        });
        ScrollView scroll=new ScrollView(this);
        scroll.addView(layout);
        setContentView(scroll);
        new Thread(this::start).start();
    }
    static JSONObject obj(Object... pairs) {
        JSONObject o=new JSONObject();
        try { for(int i=0;i<pairs.length;i+=2) o.put((String)pairs[i],pairs[i+1]); }
        catch(JSONException ex) { throw new IllegalArgumentException(ex); }
        return o;
    }
    void send(int id,String method,JSONObject params) {
        JSONObject o=obj("method",method,"params",params);
        if(id>0) try {o.put("id",id);} catch(JSONException ignored){}
        if(!closed) worker.execute(()->out.println(o.toString()));
    }
    void start() {
        String error="Не удалось запустить Codex на этом Android.";
        try (Relay tunnel=new Relay()) {
            relay=tunnel;
            File home=getFilesDir();
            File work=new File(home,"empty");
            work.mkdirs();
            ProcessBuilder pb=new ProcessBuilder(getApplicationInfo().nativeLibraryDir+"/libcodex.so","app-server","--listen", "stdio://","-c","cli_auth_credentials_store=\"file\"");
            pb.directory(work);
            File ca=new File(getCacheDir(),"trusted-roots.crt");
            try {roots=NetworkCheck.roots(ca);} catch(Exception ignored){roots=0;}
            if(roots>0){
                pb.environment().put("SSL_CERT_FILE",ca.toString());
                pb.environment().put("CODEX_CA_CERTIFICATE",ca.toString());
            }
            pb.environment().put("https_proxy",tunnel.url());
            pb.environment().put("HOME",home.toString());
            pb.environment().put("CODEX_HOME",home.toString());
            pb.environment().put("TMPDIR",getCacheDir().toString());
            pb.environment().put("HTTPS_PROXY",tunnel.url());
            pb.environment().put("NO_PROXY","localhost,127.0.0.1");
            pb.redirectError(new File("/dev/null"));
            child=pb.start();
            if(closed){child.destroy();return;}
            out=new PrintWriter(new OutputStreamWriter(child.getOutputStream(),"UTF-8"),true);
            send(1,"initialize",obj("clientInfo",obj("name","md3_phone","version","0.3")));
            BufferedReader reader=new BufferedReader(new InputStreamReader(child.getInputStream(),"UTF-8"));
            String line;
            while((line=reader.readLine())!=null && !closed) {
                JSONObject msg=new JSONObject(line);
                runOnUiThread(()->{if(!closed) receive(msg);});
            }
            error="Codex завершился. Код "+child.waitFor();
        } catch(Exception ex){error+=" "+ex.getClass().getSimpleName();}
        String finalError=error;
        runOnUiThread(()->{if(!closed){ready=false;finishWait();status.setText(finalError);}});
    }
    void account(){send(2,"account/read",obj("refreshToken",false));}
    void receive(JSONObject m){
        try {
            int id=m.optInt("id",-1);
            if(m.has("error")){
                JSONObject err=m.optJSONObject("error");
                String report="Шаг "+id+" · RPC "+(err==null?0:err.optInt("code"))+" · "+
                    NetworkCheck.reason(err==null?"":err.optString("message"));
                if(id==3){
                    finishWait();
                    String details=report+"\nCA "+roots+" · "+relay.auth;
                    status.setText(details+"\nПроверяю соединение…");
                    new Thread(()->{
                        String result=NetworkCheck.check();
                        runOnUiThread(()->{if(!closed){
                            status.setText(details+"\n"+result);
                            login.setEnabled(true);device.setEnabled(true);
                        }});
                    }).start();
                }else status.setText(report);
                return;
            }
            if(m.has("method") && m.has("id")){
                status.setText("Запрос инструмента отклонён.");
                worker.execute(()->out.println(obj("id",m.opt("id"),"error",obj("code",-32601,"message","Unsupported"))));
                return;
            }
            JSONObject r=m.optJSONObject("result");
            if(id==1){ready=true;send(0,"initialized",obj());account();}
            if(id==2){
                JSONObject a=r.optJSONObject("account");
                boolean ok=a!=null && "chatgpt".equals(a.optString("type"));
                signedIn=ok;
                if(!ok && pending){
                    timer.removeCallbacks(poll);
                    attempts++;
                    if(confirmed || attempts>=3)status.setText(confirmed?
                        "Сайт подтвердил вход. Проверяю сохранение сеанса…":
                        "Жду подтверждения от Codex. Новый код не нужен.");
                    if(attempts<40 && resumed)timer.postDelayed(poll,3000);
                    if(attempts>=40)status.setText("Сеанс пока не найден. Нажмите «Проверить вход» или отмените ожидание.");
                    return;
                }
                finishWait();
                login.setEnabled(a==null);
                device.setEnabled(a==null);
                test.setEnabled(ok);
                check.setEnabled(!ok);
                logout.setVisibility(a==null?View.GONE:View.VISIBLE);
                status.setText(ok?"Вход подтверждён. Тест расходует лимит Codex.":
                    (!failure.isEmpty()?failure:"Выберите вход через браузер."));
                if(ok)failure="";
            }
            if(id==3){
                if(!pending)return;
                boolean browser="chatgpt".equals(r.optString("type"));
                Uri uri=Uri.parse(r.getString(browser?"authUrl":"verificationUrl"));
                if(!"https".equals(uri.getScheme()) || !("auth.openai.com".equals(uri.getAuthority()) || "chatgpt.com".equals(uri.getAuthority()))) {
                    finishWait();status.setText("Неизвестный адрес входа. Остановлено.");return;
                }
                loginId=r.getString("loginId");
                check.setEnabled(true);
                status.setText(browser?"Подтвердите вход в браузере и вернитесь в MD3.":
                    "Код для сайта OpenAI\n"+r.getString("userCode")+"\nПосле подтверждения вернитесь сюда.");
                open.setVisibility(View.VISIBLE);
                open.setOnClickListener(v->{
                    try {startForegroundService(new Intent(this,LoginWait.class));}
                    catch(RuntimeException ignored){}
                    try {startActivity(new Intent(Intent.ACTION_VIEW,uri));}
                    catch(android.content.ActivityNotFoundException e){status.append("\nНужен браузер.");}
                });
                if(browser && resumed)open.performClick();
            }
            if(id==4){
                thread=r.getJSONObject("thread").getString("id");
                answer="";
                send(5,"turn/start",obj("threadId",thread,"input",new JSONArray().put(obj("type","text","text","Без инструментов ответь ровно: MD3 OK"))));
            }
            if(id==6){thread="";account();}
            JSONObject p=m.optJSONObject("params");
            if(p==null)return;
            String method=m.optString("method");
            if(method.equals("account/login/completed") && pending &&
               (p.isNull("loginId") || loginId.equals(p.optString("loginId")))){
                confirmed=p.optBoolean("success");
                if(!confirmed){
                    failure="Вход не завершён · "+NetworkCheck.reason(p.optString("error"))+" · "+relay.auth;
                    finishWait();
                }
                account();
            }
            if(method.equals("account/updated") && pending)account();
            if(thread.isEmpty() || !thread.equals(p.optString("threadId")))return;
            if(method.equals("item/completed")){
                JSONObject item=p.getJSONObject("item");
                if("agentMessage".equals(item.optString("type")))answer=item.getString("text");
            }
            if(method.equals("turn/completed")){
                boolean ok="completed".equals(p.getJSONObject("turn").optString("status"));
                status.setText(ok&&!answer.isEmpty()?"Ответ модели: "+answer:"Ответ не получен.");
                thread="";
            }
        }catch(Exception ex){status.setText("Неожиданный ответ Codex.");}
    }
    @Override protected void onDestroy(){
        closed=true;
        finishWait();
        if(child!=null)child.destroy();
        worker.shutdownNow();
        if(relay!=null)new Thread(()->{try{relay.close();}catch(IOException ignored){}}).start();
        super.onDestroy();
    }
}
