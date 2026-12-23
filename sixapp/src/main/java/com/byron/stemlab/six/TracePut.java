package com.byron.stemlab.six;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;

/** Mirrors DavMusic's existing authenticated PUT sink. Never logs keys or URLs. */
public final class TracePut implements SplitTrace.Sink {
    private static final String BASE="https://logs.hanabichengchen.space/davmusic-logs/";
    private final String key;
    private final String base;
    public TracePut(String key){this(key,BASE);}
    TracePut(String key,String base){this.key=key;this.base=base;}
    private static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format("%02x",x));return s.toString();}
    private static String digest(String s)throws Exception{return hex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));}
    private static String hmac(String key,String s)throws Exception{
        Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
        return hex(mac.doFinal(s.getBytes(StandardCharsets.UTF_8)));
    }
    @Override public boolean put(String name,byte[] data)throws Exception {
        String path="/davmusic-logs/stemlab-"+name, ts=String.valueOf(System.currentTimeMillis()/1000), nonce=UUID.randomUUID().toString();
        String canonical="PUT\n"+path+"\n"+ts+"\n"+nonce+"\n"+hex(MessageDigest.getInstance("SHA-256").digest(data));
        HttpURLConnection c=(HttpURLConnection)new URL(base+"stemlab-"+name).openConnection();
        try {
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(5000);c.setReadTimeout(8000);c.setRequestMethod("PUT");
            c.setDoOutput(true);c.setFixedLengthStreamingMode(data.length);
            c.setRequestProperty("User-Agent","StemLab/0.7");c.setRequestProperty("Content-Type","text/plain; charset=utf-8");
            c.setRequestProperty("X-Davmusic-Timestamp",ts);c.setRequestProperty("X-Davmusic-Nonce",nonce);
            c.setRequestProperty("X-Davmusic-Body-Sha256",hex(MessageDigest.getInstance("SHA-256").digest(data)));
            c.setRequestProperty("X-Davmusic-Signature",hmac(key,canonical));
            try(OutputStream out=c.getOutputStream()){out.write(data);}
            return c.getResponseCode()==200 || c.getResponseCode()==201 || c.getResponseCode()==204;
        } finally {c.disconnect();}
    }
}