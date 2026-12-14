package dev.huecoder.md3agent.probe;

import java.net.*;
import java.io.*;
import java.util.concurrent.*;

// The static Linux binary cannot use Android's DNS resolver directly.
// Tunnel encrypted HTTPS only. Never inspect TLS or log the payload.
final class Relay implements Closeable {
    final ServerSocket server = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
    final ExecutorService pool = Executors.newCachedThreadPool();
    final java.util.Set<Socket> active = ConcurrentHashMap.newKeySet();
    Relay() throws IOException {
        pool.execute(() -> {
            while (!server.isClosed()) try {
                Socket s = server.accept();
                active.add(s);
                pool.execute(() -> handle(s));
            } catch (IOException ex) { break; }
        });
    }
    String url() { return "http://127.0.0.1:" + server.getLocalPort(); }
    void handle(Socket local) {
        Socket remote = new Socket();
        active.add(remote);
        try (Socket l = local; Socket r = remote) {
            l.setSoTimeout(10000);
            InputStream in = l.getInputStream();
            StringBuilder h = new StringBuilder();
            while (h.length() < 8192) {
                int c = in.read();
                if (c < 0) return;
                h.append((char)c);
                if (h.length() >= 4 && h.substring(h.length()-4).equals("\r\n\r\n")) break;
            }
            String[] first = h.toString().split(" ", 3);
            if (first.length != 3 || !first[0].equals("CONNECT") ||
                !first[1].matches("([a-z0-9-]+\\.)*(openai\\.com|chatgpt\\.com):443")) return;
            r.connect(new InetSocketAddress(first[1].split(":")[0],443),15000);
            l.getOutputStream().write("HTTP/1.1 200 Connection Established\r\n\r\n".getBytes("US-ASCII"));
            l.setSoTimeout(0);
            pool.execute(() -> copy(l,r));
            copy(r,l);
        } catch (IOException ignored) {
        } finally { active.remove(local); active.remove(remote); }
    }
    static void copy(Socket from, Socket to) {
        try {
            byte[] b = new byte[16384];
            InputStream in = from.getInputStream();
            OutputStream out = to.getOutputStream();
            int n;
            while ((n=in.read(b))!=-1) out.write(b,0,n);
            to.shutdownOutput();
        } catch (IOException ignored) {}
    }
    public void close() throws IOException {
        server.close();
        for (Socket s: active) s.close();
        pool.shutdownNow();
    }
}
