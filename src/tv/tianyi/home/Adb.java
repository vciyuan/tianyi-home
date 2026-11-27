package tv.tianyi.home;

import android.content.Context;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;

import javax.crypto.Cipher;

/**
 * 极简 ADB 客户端：通过电视已开启的网络 ADB（127.0.0.1:5555）连接本机，
 * 以 shell 身份执行命令。用于读取正在播放的媒体信息、切换 HDMI 信号源。
 * 首次连接时电视会弹出「允许调试」，选择「始终允许」后即可长期使用。
 */
public final class Adb {
    private static final int CNXN = 0x4e584e43, AUTH = 0x48545541, OPEN = 0x4e45504f,
            OKAY = 0x59414b4f, CLSE = 0x45534c43, WRTE = 0x45545257;
    private static final byte[] SHA1_PREFIX = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e,
            0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};

    private static Adb inst;
    private final File dir;
    private Socket sock;
    private DataInputStream in;
    private OutputStream out;
    private int nextId = 1;
    private KeyPair keys;
    public volatile String status = "未连接";

    public static synchronized Adb get(Context c) {
        if (inst == null) inst = new Adb(c.getApplicationContext().getFilesDir());
        return inst;
    }

    private Adb(File dir) { this.dir = dir; }

    public boolean connected() { return sock != null; }

    /** 执行 shell 命令并返回输出；失败时重连一次。 */
    public synchronized String shell(String cmd) throws IOException {
        try {
            ensure();
            return run(cmd);
        } catch (IOException e) {
            close();
            ensure();
            return run(cmd);
        }
    }

    public synchronized void close() {
        try { if (sock != null) sock.close(); } catch (IOException ignored) { }
        sock = null; in = null; out = null;
    }

    private void ensure() throws IOException {
        if (sock != null) return;
        loadKeys();
        Socket s = new Socket();
        s.connect(new InetSocketAddress("127.0.0.1", 5555), 3000);
        s.setSoTimeout(8000);
        sock = s;
        in = new DataInputStream(s.getInputStream());
        out = s.getOutputStream();
        status = "正在连接";
        send(CNXN, 0x01000000, 256 * 1024, "host::\0".getBytes(StandardCharsets.UTF_8));
        boolean signed = false;
        try {
            while (true) {
                Msg m = read();
                if (m.cmd == CNXN) { status = "已连接"; s.setSoTimeout(10000); return; }
                if (m.cmd == AUTH && m.a0 == 1) {
                    if (!signed) {
                        send(AUTH, 2, 0, sign(m.data));
                        signed = true;
                    } else {
                        status = "请在电视弹窗中选择「始终允许」";
                        send(AUTH, 3, 0, publicKeyBytes());
                        s.setSoTimeout(90000);
                    }
                }
            }
        } catch (IOException e) {
            close();
            if (!status.startsWith("请在")) status = "连接失败";
            throw e;
        }
    }

    private String run(String cmd) throws IOException {
        int local = nextId++;
        send(OPEN, local, 0, ("shell:" + cmd + "\0").getBytes(StandardCharsets.UTF_8));
        int remote = 0;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        while (true) {
            Msg m = read();
            if (m.a1 != local) continue;
            if (m.cmd == OKAY) {
                remote = m.a0;
            } else if (m.cmd == WRTE) {
                remote = m.a0;
                buf.write(m.data);
                send(OKAY, local, remote, new byte[0]);
            } else if (m.cmd == CLSE) {
                if (remote != 0) send(CLSE, local, remote, new byte[0]);
                break;
            }
        }
        return new String(buf.toByteArray(), StandardCharsets.UTF_8);
    }

    private static final class Msg { int cmd, a0, a1; byte[] data; }

    private Msg read() throws IOException {
        byte[] h = new byte[24];
        in.readFully(h);
        ByteBuffer b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
        Msg m = new Msg();
        m.cmd = b.getInt(); m.a0 = b.getInt(); m.a1 = b.getInt();
        int len = b.getInt();
        m.data = new byte[len];
        if (len > 0) in.readFully(m.data);
        return m;
    }

    private void send(int cmd, int a0, int a1, byte[] data) throws IOException {
        int sum = 0;
        for (byte x : data) sum += x & 0xff;
        ByteBuffer b = ByteBuffer.allocate(24 + data.length).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(cmd).putInt(a0).putInt(a1).putInt(data.length).putInt(sum).putInt(~cmd);
        b.put(data);
        out.write(b.array());
        out.flush();
    }

    private byte[] sign(byte[] token) throws IOException {
        try {
            Cipher c = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            c.init(Cipher.ENCRYPT_MODE, keys.getPrivate());
            c.update(SHA1_PREFIX);
            return c.doFinal(token);
        } catch (Exception e) {
            throw new IOException(e);
        }
    }

    private byte[] publicKeyBytes() {
        RSAPublicKey pub = (RSAPublicKey) keys.getPublic();
        BigInteger n = pub.getModulus();
        BigInteger r32 = BigInteger.ONE.shiftLeft(32);
        BigInteger n0inv = r32.subtract(n.mod(r32).modInverse(r32));
        BigInteger rr = BigInteger.ONE.shiftLeft(4096).mod(n);
        ByteBuffer b = ByteBuffer.allocate(4 + 4 + 256 + 256 + 4).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(64);
        b.putInt(n0inv.intValue());
        putLE(b, n);
        putLE(b, rr);
        b.putInt(pub.getPublicExponent().intValue());
        String s = Base64.encodeToString(b.array(), Base64.NO_WRAP) + " tianyi@tvhome\0";
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static void putLE(ByteBuffer b, BigInteger v) {
        byte[] be = v.toByteArray();
        byte[] fixed = new byte[256];
        int copy = Math.min(be.length, 256);
        System.arraycopy(be, be.length - copy, fixed, 256 - copy, copy);
        for (int i = 255; i >= 0; i--) b.put(fixed[i]);
    }

    private void loadKeys() throws IOException {
        if (keys != null) return;
        File pri = new File(dir, "adbkey"), pub = new File(dir, "adbkey.pub");
        try {
            KeyFactory kf = KeyFactory.getInstance("RSA");
            if (pri.exists() && pub.exists()) {
                PrivateKey p = kf.generatePrivate(new PKCS8EncodedKeySpec(readAll(pri)));
                RSAPublicKey q = (RSAPublicKey) kf.generatePublic(new X509EncodedKeySpec(readAll(pub)));
                keys = new KeyPair(q, p);
                return;
            }
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            keys = g.generateKeyPair();
            writeAll(pri, keys.getPrivate().getEncoded());
            writeAll(pub, keys.getPublic().getEncoded());
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException(e);
        }
    }

    private static byte[] readAll(File f) throws IOException {
        try (FileInputStream s = new FileInputStream(f)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = s.read(buf)) > 0) o.write(buf, 0, n);
            return o.toByteArray();
        }
    }

    private static void writeAll(File f, byte[] d) throws IOException {
        try (FileOutputStream s = new FileOutputStream(f)) { s.write(d); }
    }
}
