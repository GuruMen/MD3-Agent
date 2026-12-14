package dev.huecoder.md3agent.probe;

import java.io.*;
import java.net.*;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.Base64;
import javax.net.ssl.*;

final class NetworkCheck {
    static int roots(File dest) throws Exception {
        TrustManagerFactory f=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        f.init((KeyStore)null);
        int count=0;
        try (Writer w=new OutputStreamWriter(new FileOutputStream(dest),"US-ASCII")) {
            for(TrustManager tm:f.getTrustManagers()) if(tm instanceof X509TrustManager) {
                for(X509Certificate root:((X509TrustManager)tm).getAcceptedIssuers()) {
                    w.write("-----BEGIN CERTIFICATE-----\n");
                    w.write(Base64.getMimeEncoder(64,new byte[]{10}).encodeToString(root.getEncoded()));
                    w.write("\n-----END CERTIFICATE-----\n");
                    count++;
                }
            }
        }
        return count;
    }

    static String check() {
        HttpsURLConnection c=null;
        try {
            c=(HttpsURLConnection)new URL("https://auth.openai.com/").openConnection();
            c.setInstanceFollowRedirects(false);
            c.setRequestMethod("HEAD");
            c.setConnectTimeout(6500);
            c.setReadTimeout(6500);
            return "Android HTTPS "+c.getResponseCode()+" (проверка сайта)";
        } catch(UnknownHostException e){return "Android DNS";}
        catch(SSLException e){return "Android TLS";}
        catch(SocketTimeoutException e){return "Android timeout";}
        catch(Exception e){return "Android "+e.getClass().getSimpleName();}
        finally {if(c!=null)c.disconnect();}
    }

    static String reason(String raw) {
        String s=raw.toLowerCase(java.util.Locale.ROOT);
        if(s.contains("persist")||s.contains("keyring")||s.contains("storage"))return "сохранение сессии";
        if(s.contains("expired"))return "истёк срок входа";
        if(s.contains("exchange"))return "обмен подтверждения";
        if(s.contains("experimental")||s.contains("unsupported")||s.contains("unknown variant"))return "протокол";
        if(s.contains("certificate")||s.contains("tls"))return "сертификаты TLS";
        if(s.contains("timeout")||s.contains("timed out"))return "тайм-аут";
        for(int code:new int[]{400,401,403,404,408,429,500,502,503,504})
            if(s.matches("(?s).*\\b"+code+"\\b.*"))return "HTTP "+code;
        if(s.contains("sending request"))return "сбой отправки";
        if(s.contains("decode")||s.contains("parse"))return "формат ответа";
        return "ошибка запроса";
    }
}
