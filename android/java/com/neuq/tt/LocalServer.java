package com.neuq.tt;

import android.content.Context;
import android.content.res.AssetManager;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;

public class LocalServer {
    private static int port = -1;

    public static int start(Context ctx) {
        if (port > 0) return port;
        final AssetManager am = ctx.getAssets();
        int[] cands = {8791, 8792, 8793, 8794, 8795};
        for (final int p : cands) {
            try {
                final ServerSocket ss = new ServerSocket(p, 8, InetAddress.getByName("127.0.0.1"));
                port = p;
                Thread t = new Thread(new Runnable() {
                    public void run() {
                        while (true) {
                            try {
                                Socket s = ss.accept();
                                new Thread(new Handler(am, s)).start();
                            } catch (Exception e) { return; }
                        }
                    }
                });
                t.setDaemon(true);
                t.start();
                return port;
            } catch (Exception e) { }
        }
        port = 8799;
        return port;
    }

    private static class Handler implements Runnable {
        private final AssetManager am;
        private final Socket s;
        Handler(AssetManager am, Socket s) { this.am = am; this.s = s; }

        public void run() {
            try {
                InputStream in = s.getInputStream();
                StringBuilder head = new StringBuilder();
                byte[] buf = new byte[1024];
                while (true) {
                    int n = in.read(buf);
                    if (n <= 0) break;
                    head.append(new String(buf, 0, n, "UTF-8"));
                    if (head.indexOf("\r\n\r\n") >= 0 || head.length() > 4096) break;
                }
                String line = head.toString().split("\r\n")[0];
                String path = "/index.html";
                String[] parts = line.split(" ");
                if (parts.length >= 2) path = parts[1];
                int q = path.indexOf('?');
                if (q > 0) path = path.substring(0, q);
                if (path.equals("/") || path.length() == 0) path = "/index.html";
                String asset = path.startsWith("/") ? path.substring(1) : path;
                byte[] data;
                int code = 200;
                String type = "text/html; charset=utf-8";
                try {
                    InputStream ais = am.open(asset);
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    byte[] b2 = new byte[8192];
                    int n;
                    while ((n = ais.read(b2)) > 0) bo.write(b2, 0, n);
                    ais.close();
                    data = bo.toByteArray();
                } catch (IOException e) {
                    code = 404;
                    data = "not found".getBytes("UTF-8");
                    type = "text/plain; charset=utf-8";
                }
                OutputStream os = s.getOutputStream();
                String hdr = "HTTP/1.1 " + code + (code == 200 ? " OK" : " Not Found") + "\r\n"
                        + "Content-Type: " + type + "\r\n"
                        + "Content-Length: " + data.length + "\r\n"
                        + "Cache-Control: no-store\r\n"
                        + "Connection: close\r\n\r\n";
                os.write(hdr.getBytes("UTF-8"));
                os.write(data);
                os.flush();
                os.close();
                s.close();
            } catch (Exception e) {
                try { s.close(); } catch (Exception e2) { }
            }
        }
    }
}
