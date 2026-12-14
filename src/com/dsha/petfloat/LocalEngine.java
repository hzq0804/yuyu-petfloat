package com.dsha.petfloat;

import android.content.Context;
import android.system.Os;

import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.tukaani.xz.XZInputStream;

/**
 * 本机引擎：把打包在 assets/runtime 里的 Ubuntu + Node + DeepSeek Harness
 * 解到私有目录，再用 proot 跑起来，全程在这台手机上，不需要电脑。
 */
public class LocalEngine {

    public interface Progress {
        void onStage(String text, int percent);   // percent < 0 表示不确定
        void onReady(String url);
        void onFail(String reason);
    }

    private static final String ASSET_XZ = "runtime/rootfs-arm64-v8a.tar.xz";
    private static final String MARK = ".rootfs-ok";
    private static final long TAR_BYTES = 781720037L;  // manifest: uncompressedBytes
    private static final Pattern TOKEN = Pattern.compile(
            "(http://127\\.0\\.0\\.1:\\d+/\\?token=[A-Za-z0-9_-]+)");

    private static LocalEngine inst;

    private final Context app;
    private Process proc;
    private volatile String url;
    private volatile boolean running;
    private volatile String lastLog = "";
    private int port = 3080;

    private LocalEngine(Context c) { this.app = c.getApplicationContext(); }

    public static synchronized LocalEngine get(Context c) {
        if (inst == null) inst = new LocalEngine(c);
        return inst;
    }

    public boolean isRunning() { return running && url != null; }
    public String url() { return url; }
    public String lastLog() { return lastLog; }

    private File base() { return new File(app.getFilesDir(), "runtime"); }
    private File rootfs() { return new File(base(), "rootfs"); }
    private boolean installed() { return new File(rootfs(), MARK).isFile(); }

    public void start(final String apiKey, final Progress cb) {
        if (isRunning()) { cb.onReady(url); return; }
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (!installed()) {
                        cb.onStage("正在铺开 Linux 环境（只需一次，约 1~2 分钟）", 0);
                        unpack(cb);
                    }
                    // 插件安装/启用已下沉到 PluginManager，由用户在插件管理页触发；启动不再自动铺包。
                    launch(apiKey, cb);
                } catch (Throwable t) {
                    running = false;
                    String msg = (t.getMessage() == null ? t.toString() : t.getMessage());
                    cb.onFail("本机引擎没起来：" + msg
                            + (lastLog.length() > 0 ? "\n" + tail(lastLog, 400) : ""));
                }
            }
        }).start();
    }

    public void stop() {
        running = false;
        url = null;
        try {
            File pid = new File(rootfs(), "tmp/dsh-web.pid");
            if (pid.isFile()) {
                String s = readText(pid).trim();
                Os.kill(Integer.parseInt(s), 15);
            }
        } catch (Throwable ignored) { }
        try {
            if (proc != null) {
                int pid = pidOf(proc);
                if (pid > 0) Os.kill(pid, 3);  // SIGQUIT，proot 只认这个
            }
        } catch (Throwable ignored) { }
        try { if (proc != null) proc.destroy(); } catch (Throwable ignored) { }
        proc = null;
    }

    private static int pidOf(Process p) {
        try {
            java.lang.reflect.Field f = p.getClass().getDeclaredField("pid");
            f.setAccessible(true);
            return f.getInt(p);
        } catch (Throwable t) { return -1; }
    }

    // ================= rootfs 解包 =================
    private void unpack(Progress cb) throws Exception {
        File rf = rootfs();
        File tmp = new File(base(), "rootfs.new");
        deleteRec(tmp);
        tmp.mkdirs();

        InputStream raw = app.getAssets().open(ASSET_XZ);
        XZInputStream xz = new XZInputStream(raw, 8 * 1024 * 1024);
        Tar tar = new Tar(xz);
        int lastPct = -1;
        while (true) {
            Tar.Entry e = tar.next();
            if (e == null) break;
            File f = new File(tmp, e.name);
            File parent = f.getParentFile();
            if (parent != null) parent.mkdirs();
            if (e.type == '5') {
                f.mkdirs();
                chmod(f, e.mode);
            } else if (e.type == '2') {
                try {
                    if (f.exists()) f.delete();
                    Os.symlink(e.link, f.getAbsolutePath());
                } catch (Throwable ignored) { }
            } else if (e.type == '0') {
                java.io.OutputStream fo = new BufferedOutputStream(new FileOutputStream(f), 1 << 16);
                tar.writeTo(fo);
                fo.flush();
                fo.close();
                chmod(f, e.mode);
            } else {
                tar.skipData();
            }
            int pct = (int) Math.min(99, tar.pos() * 100 / TAR_BYTES);
            if (pct != lastPct) {
                lastPct = pct;
                cb.onStage("正在铺开 Linux 环境（只需一次）", pct);
            }
        }
        xz.close();
        raw.close();

        new File(tmp, MARK).createNewFile();
        deleteRec(rf);
        if (!tmp.renameTo(rf)) throw new IOException("rootfs 落盘失败");
        cb.onStage("环境就绪", 100);
    }

    // ================= 路径访问器（供 PluginManager 复用，不硬编码）=================
    /** rootfs 根目录（filesDir/runtime/rootfs）。 */
    public File rootfsDir() { return rootfs(); }
    /** 插件包安装落点：<rootfs>/opt/dsh/node_modules。 */
    public File nodeModulesDir() { return new File(rootfs(), "opt/dsh/node_modules"); }
    /** dsh home：<rootfs>/root/.dsh（DSH_HOME=/root/.dsh）。 */
    public File dshHomeDir() { return new File(rootfs(), "root/.dsh"); }

    private void chmod(File f, int mode) {
        try { Os.chmod(f.getAbsolutePath(), mode & 0777); } catch (Throwable ignored) { }
    }

    private void deleteRec(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteRec(k);
        }
        f.delete();
    }

    private static String readText(File f) throws IOException {
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        byte[] b = new byte[1024];
        int n;
        while ((n = in.read(b)) > 0) bo.write(b, 0, n);
        in.close();
        return new String(bo.toByteArray(), "UTF-8");
    }

    private static String tail(String s, int n) {
        return s.length() <= n ? s : s.substring(s.length() - n);
    }

    // ================= 启动 proot =================
    private void launch(String apiKey, Progress cb) throws Exception {
        cb.onStage("正在启动 Harness", -1);
        String nativeDir = app.getApplicationInfo().nativeLibraryDir;
        File tmpDir = new File(app.getCacheDir(), "proot-tmp");
        tmpDir.mkdirs();
        File rf = rootfs();
        new File(rf, "tmp").mkdirs();
        new File(rf, "root/.l2s").mkdirs();
        new File(rf, "var/lib/dsh-app/empty").mkdirs();
        new File(rf, "var/lib/dsh-app/shm").mkdirs();

        port = 3080;
        try {
            java.net.ServerSocket ss = new java.net.ServerSocket();
            ss.bind(new java.net.InetSocketAddress("127.0.0.1", port));
            ss.close();
        } catch (Throwable t) {
            java.net.ServerSocket ss2 = new java.net.ServerSocket(0, 0,
                    java.net.InetAddress.getByName("127.0.0.1"));
            port = ss2.getLocalPort();
            ss2.close();
        }

        List<String> cmd = new ArrayList<>();
        cmd.add(nativeDir + "/libproot.so");
        cmd.add("--kill-on-exit");
        cmd.add("--link2symlink");
        cmd.add("--sysvipc");
        cmd.add("-L");
        cmd.add("-0");
        cmd.add("--rootfs=" + rf.getAbsolutePath());
        cmd.add("--cwd=/root");
        String[][] binds = {
                {"/dev", null}, {"/dev/urandom", "/dev/random"}, {"/proc", null},
                {"/proc/self/fd", "/dev/fd"}, {"/proc/self/fd/0", "/dev/stdin"},
                {"/proc/self/fd/1", "/dev/stdout"}, {"/proc/self/fd/2", "/dev/stderr"},
                {"/sys", null},
                {rf.getAbsolutePath() + "/var/lib/dsh-app/empty", "/sys/fs/selinux"},
                {rf.getAbsolutePath() + "/var/lib/dsh-app/shm", "/dev/shm"},
                {"/system", null}, {"/apex", null}
        };
        for (String[] bd : binds) {
            cmd.add("-b");
            cmd.add(bd[1] == null ? bd[0] : (bd[0] + ":" + bd[1]));
        }
        cmd.add("/usr/bin/env");
        cmd.add("-i");
        cmd.add("HOME=/root");
        cmd.add("USER=root");
        cmd.add("LOGNAME=root");
        cmd.add("SHELL=/bin/bash");
        cmd.add("PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin");
        cmd.add("LANG=C.UTF-8");
        cmd.add("TERM=xterm-256color");
        cmd.add("TMPDIR=/tmp");
        cmd.add("DSH_HOME=/root/.dsh");
        cmd.add("XDG_DATA_DIRS=/usr/local/share:/usr/share:/system");
        cmd.add("pnpm_config_registry=https://registry.npmmirror.com/");
        cmd.add("UV_USE_IO_URING=0");
        cmd.add("NARB_DISABLE_NATIVE_CACHE=1");
        cmd.add("NODE_OPTIONS=--dns-result-order=ipv4first");
        if (apiKey != null && apiKey.trim().length() > 8) {
            cmd.add("DEEPSEEK_API_KEY=" + apiKey.trim());
        }
        cmd.add("/bin/sh");
        cmd.add("-c");
        cmd.add("echo $$ > /tmp/dsh-web.pid; exec /usr/local/bin/dsh web "
                + "--patch /etc/dsh-app/dsh-web.patch.yml --host 127.0.0.1 --port " + port + " --no-open");

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);
        pb.directory(rf);
        pb.environment().put("PROOT_LOADER", nativeDir + "/libproot-loader.so");
        pb.environment().put("PROOT_TMP_DIR", tmpDir.getAbsolutePath());
        pb.environment().put("PROOT_L2S_DIR", rf.getAbsolutePath() + "/root/.l2s");
        pb.environment().put("LD_LIBRARY_PATH", nativeDir);
        proc = pb.start();
        running = true;

        final BufferedReader rd = new BufferedReader(new InputStreamReader(proc.getInputStream()));
        final StringBuilder sb = new StringBuilder();
        Thread reader = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String line;
                    while ((line = rd.readLine()) != null) {
                        sb.append(line).append('\n');
                        if (sb.length() > 20000) sb.delete(0, sb.length() - 20000);
                        lastLog = sb.toString();
                        if (url == null) {
                            Matcher m = TOKEN.matcher(line);
                            if (m.find()) url = m.group(1);
                        }
                    }
                } catch (Throwable ignored) { }
            }
        });
        reader.start();

        long deadline = System.currentTimeMillis() + 180000;
        while (System.currentTimeMillis() < deadline) {
            if (url != null) break;
            if (proc != null && !proc.isAlive()) {
                Thread.sleep(800);
                if (url != null) break;
                throw new IOException("进程退出了，没拿到访问链接");
            }
            Thread.sleep(250);
        }
        if (url == null) throw new IOException("等了 3 分钟还没起来");
        cb.onReady(url);
    }

    /** 极简 tar 解析：够解 Ubuntu Base（只有目录/文件/相对符号链接，含 GNU 长名与 pax）。 */
    private static class Tar {
        static class Entry {
            String name, link;
            char type;
            long size;
            int mode;
        }

        private final InputStream in;
        private final byte[] hdr = new byte[512];
        private long consumed = 0;
        private long remain = 0;
        private long curSize = 0;

        Tar(InputStream in) { this.in = in; }

        long pos() { return consumed; }

        private boolean readHdr() throws IOException {
            int got = 0;
            while (got < 512) {
                int r = in.read(hdr, got, 512 - got);
                if (r < 0) {
                    if (got == 0) return false;
                    throw new IOException("tar 头被截断");
                }
                got += r;
            }
            consumed += 512;
            return true;
        }

        Entry next() throws IOException {
            String longName = null;
            while (true) {
                if (!readHdr()) return null;
                String name = cstr(hdr, 0, 100);
                if (name.length() == 0) return null;
                String prefix = cstr(hdr, 345, 155);
                if (prefix.length() > 0) name = prefix + "/" + name;
                char type = (char) hdr[156];
                long size = octal(hdr, 124, 12);
                int mode = (int) octal(hdr, 100, 8);

                if (type == 'L') {          // GNU 长名字
                    byte[] all = new byte[(int) size];
                    readFully(all);
                    skipPad(size);
                    longName = cstr(all, 0, all.length);
                    continue;
                }
                if (type == 'x' || type == 'g') {   // pax
                    byte[] all = new byte[(int) size];
                    readFully(all);
                    skipPad(size);
                    String s = new String(all, "UTF-8");
                    int i = s.indexOf(" path=");
                    if (i >= 0) {
                        int st = i + 6;
                        int en = s.indexOf('\n', st);
                        longName = s.substring(st, en > 0 ? en : s.length());
                    }
                    continue;
                }
                Entry e = new Entry();
                e.name = longName != null ? longName : name;
                e.type = (type == 0 || type == '0') ? '0' : type;
                e.size = size;
                e.mode = mode;
                e.link = cstr(hdr, 157, 100);
                remain = size;
                curSize = size;
                return e;
            }
        }

        void writeTo(java.io.OutputStream fo) throws IOException {
            byte[] b = new byte[65536];
            while (remain > 0) {
                int can = (int) Math.min(remain, b.length);
                int r = in.read(b, 0, can);
                if (r < 0) throw new IOException("tar 内容截断");
                fo.write(b, 0, r);
                remain -= r;
                consumed += r;
            }
            padOut();
        }

        void skipData() throws IOException {
            byte[] b = new byte[65536];
            while (remain > 0) {
                int can = (int) Math.min(remain, b.length);
                int r = in.read(b, 0, can);
                if (r < 0) throw new IOException("tar 内容截断");
                remain -= r;
                consumed += r;
            }
            padOut();
        }

        private void readFully(byte[] b) throws IOException {
            int got = 0;
            while (got < b.length) {
                int r = in.read(b, got, b.length - got);
                if (r < 0) throw new IOException("tar 头数据截断");
                got += r;
            }
            consumed += b.length;
        }

        private void skipPad(long size) throws IOException {
            long pad = (512 - (size % 512)) % 512;
            byte[] b = new byte[(int) pad];
            if (pad > 0) readFully(b);
        }

        private void padOut() throws IOException {
            long pad = (512 - (curSize % 512)) % 512;
            if (pad > 0) readFully(new byte[(int) pad]);
        }

        private static String cstr(byte[] b, int o, int len) {
            int i = 0;
            while (i < len && b[o + i] != 0) i++;
            return new String(b, o, i);
        }

        private static long octal(byte[] b, int o, int len) {
            String s = cstr(b, o, len).trim();
            if (s.length() == 0) return 0;
            try { return Long.parseLong(s, 8); } catch (Exception e) { return 0; }
        }
    }
}
