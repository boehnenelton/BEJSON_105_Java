/*
 * File Name:       ResilientPidLock.java
 * Relative Path:   src/main/java/com/boehnenelton/bejson/core105/ResilientPidLock.java
 * Description:     Port of ResilientPIDLock (lib_bejson_Core_bejson_core.py 3.5.3): cross-process mutex for one file,
 *                  an atomic-mkdir lock directory "<path>.lockdir" with lock_meta.json {pid, timestamp, token}.
 *                  Same on-disk layout as the Python/other-language libraries, so handles interoperate.
 *                  Stale-lock recovery follows the 3.5.3 reclaim-guard design: an atomic "<lockdir>.reclaim" guard
 *                  directory serialises reclaimers, the observed owner is re-verified (token + pid) under the guard,
 *                  and the dead lock directory is renamed to a unique ".stale-<hex>" tombstone before it is deleted.
 *                  Use: try (ResilientPidLock l = ResilientPidLock.enter(path, 10)) { ... }
 * Android note:    PID liveness uses /proc/&lt;pid&gt; where available, else ProcessHandle (Java 9+) by reflection.
 * VERSION:         2.0.0 (reference 3.5.3)
 * Release_Version: 320
 * Author:          Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
 * RELATIONAL_ID:   0372b207-4326-47b2-803f-36c51837128a
 *
 * Deviations from the Python reference:
 *   - Python additionally takes an advisory fcntl.flock on lock_meta.json while held. No process ever consults that
 *     flock (staleness is decided from pid/token), and Java cannot take a flock, so it is omitted.
 *   - The meta file is published atomically (temp file inside the lock dir + rename) so a reader never sees a torn
 *     file (kept from the 104 Java port's hardening); Python writes it in place.
 *   - A reclaimed tombstone that cannot be deleted is left in place (rmtree ignore_errors), like Python.
 */
package com.boehnenelton.bejson.core105;

import java.io.File;
import java.lang.reflect.Method;
import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class ResilientPidLock implements AutoCloseable {

    private static final Logger LOG = Logger.getLogger("lib_bejson_Core_bejson_core");

    /** Owner may be between mkdir() and writing meta: only stale after this many seconds. */
    static final double NO_META_GRACE_SECONDS = 5.0;
    /** A reclaim guard is held for microseconds; older than this = its holder died. */
    static final double GUARD_STALE_SECONDS = 5.0;
    static final double POLL = 0.1;

    private final String target;
    private final File lockDir;
    private final File metaFile;
    private final double timeout;
    private String token;

    public ResilientPidLock(String targetPath, int timeoutSeconds) {
        this.target = targetPath;
        this.lockDir = new File(targetPath + ".lockdir");
        this.metaFile = new File(lockDir, "lock_meta.json");
        this.timeout = timeoutSeconds;
    }

    public ResilientPidLock(String targetPath) { this(targetPath, 10); }

    /** Context-manager entry: acquires or throws BejsonOSError(53, E_MFDB_CORE_LOCK_FAILED). */
    public static ResilientPidLock enter(String targetPath, int timeoutSeconds) {
        ResilientPidLock l = new ResilientPidLock(targetPath, timeoutSeconds);
        if (!l.acquire()) {
            throw new BejsonOSError(53, "Mutex lock timeout expired (E_MFDB_CORE_LOCK_FAILED)");
        }
        return l;
    }

    // ------------------------------------------------------------ pid helpers

    private static volatile long cachedPid = -2;

    /** PID of this process (Android and desktop JVMs). */
    public static long currentPid() {
        long p = cachedPid;
        if (p != -2) return p;
        p = -1;
        try {
            Class<?> ph = Class.forName("java.lang.ProcessHandle");
            Object cur = ph.getMethod("current").invoke(null);
            p = ((Number) ph.getMethod("pid").invoke(cur)).longValue();
        } catch (Throwable ignored) {
            // not Java 9+
        }
        if (p < 0) {
            try {
                Class<?> pr = Class.forName("android.os.Process");
                p = ((Number) pr.getMethod("myPid").invoke(null)).longValue();
            } catch (Throwable ignored) {
                // not Android
            }
        }
        if (p < 0) {
            try {
                p = Long.parseLong(new File("/proc/self").getCanonicalFile().getName());
            } catch (Throwable ignored) {
                p = Math.abs(System.identityHashCode(ResilientPidLock.class));
            }
        }
        cachedPid = p;
        return p;
    }

    static boolean pidAlive(long pid) {
        if (pid == currentPid()) return true;
        File procRoot = new File("/proc");
        if (procRoot.isDirectory()) {
            return new File(procRoot, Long.toString(pid)).exists();
        }
        try {
            Class<?> ph = Class.forName("java.lang.ProcessHandle");
            Method of = ph.getMethod("of", long.class);
            Object opt = of.invoke(null, Long.valueOf(pid));
            return ((Boolean) opt.getClass().getMethod("isPresent").invoke(opt)).booleanValue();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Python _pid_alive(pid): non-int and pid <= 0 are dead; bool counts as int (True == 1). */
    static boolean pidAliveValue(Object pid) {
        long v;
        if (pid instanceof Boolean) v = ((Boolean) pid).booleanValue() ? 1 : 0;
        else if (pid instanceof Long) v = ((Long) pid).longValue();
        else if (pid instanceof Integer) v = ((Integer) pid).longValue();
        else if (pid instanceof BigInteger) return false; // a pid beyond 63 bits cannot exist (os.kill -> OverflowError / dead)
        else return false;
        if (v <= 0) return false;
        return pidAlive(v);
    }

    // ------------------------------------------------------------ internals

    /** Parsed lock_meta.json at the lock's own meta path, or null when missing / unreadable / not an object. */
    private Map<String, Object> readMeta() {
        try {
            Object m = Json.loads(PyFs.readText(metaFile.getPath()));
            return m instanceof Map ? Json.asMap(m) : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private boolean lockDirIsStale(Map<String, Object> meta) {
        if (meta == null) {
            // No readable meta: owner is mid-acquire or crashed right after mkdir(); stale only after a grace period.
            if (!lockDir.exists()) return false;
            double age = (System.currentTimeMillis() - lockDir.lastModified()) / 1000.0;
            return age > NO_META_GRACE_SECONDS;
        }
        return !pidAliveValue(meta.get("pid"));
    }

    /** Renames path to a unique tombstone (atomic; only one caller can win) then deletes it. */
    private boolean tombstone(File path, String kind) {
        File tomb = new File(path.getPath() + "." + kind + "-" + PyFs.uuidHex());
        if (!path.renameTo(tomb)) return false;
        PyFs.rmtree(tomb);
        return true;
    }

    /** Removes a lock directory observed to be stale - identity-checked under the reclaim guard. */
    private void reclaimStale(Map<String, Object> observed) {
        File guard = new File(lockDir.getPath() + ".reclaim");
        if (!guard.mkdir()) {
            if (guard.exists()) {
                double age = (System.currentTimeMillis() - guard.lastModified()) / 1000.0;
                if (age > GUARD_STALE_SECONDS) tombstone(guard, "dead"); // abandoned guard (holder died)
            }
            return; // let the caller retry
        }
        try {
            Map<String, Object> current = readMeta();
            boolean sameOwner = (current == null && observed == null)
                    || (current != null && observed != null
                        && Json.pyEquals(current.get("token"), observed.get("token"))
                        && Json.pyEquals(current.get("pid"), observed.get("pid")));
            if (!sameOwner || !lockDir.exists() || !lockDirIsStale(current)) return; // replaced or revived since we looked
            tombstone(lockDir, "stale");
        } finally {
            guard.delete();
        }
    }

    /** Result of one mkdir attempt. */
    private static final int HELD = 0;
    private static final int TAKEN = 1;
    private static final int RETRY = 2;

    private int tryCreate() {
        if (!lockDir.mkdir()) {
            if (lockDir.exists()) return TAKEN;
            File parent = lockDir.getAbsoluteFile().getParentFile();
            if (parent != null && !parent.exists()) throw BejsonOSError.notFound(lockDir.getPath());
            throw new BejsonOSError(13, "Permission denied: '" + lockDir.getPath() + "'", BejsonOSError.Kind.PERMISSION, null);
        }
        String tok = PyFs.uuidHex();
        File tmp = new File(lockDir, ".meta-" + tok + ".tmp");
        try {
            Map<String, Object> meta = new LinkedHashMap<String, Object>();
            meta.put("pid", Long.valueOf(currentPid()));
            meta.put("timestamp", Long.valueOf(System.currentTimeMillis() / 1000L));
            meta.put("token", tok);
            PyFs.writeText(tmp.getPath(), Json.dumps(meta));
            PyFs.replace(tmp, metaFile);
        } catch (java.io.IOException e) {
            return failedWrite(tmp, BejsonOSError.wrap(e, lockDir.getPath()));
        } catch (BejsonOSError e) {
            return failedWrite(tmp, e);
        }
        this.token = tok;
        return HELD;
    }

    /** Meta write failed: if our directory vanished under us we lost a race (retry); else remove it and raise. */
    private int failedWrite(File tmp, BejsonOSError cause) {
        tmp.delete();
        if (!lockDir.exists()) return RETRY;
        lockDir.delete(); // rmdir: only succeeds when empty, like Python
        throw cause;
    }

    // ------------------------------------------------------------ public API

    /** Takes the lock, waiting up to the timeout (a timeout of 0 never tries, like Python). False on timeout. */
    public boolean acquire() {
        long start = System.nanoTime();
        while ((System.nanoTime() - start) / 1e9 < timeout) {
            int r = tryCreate();
            if (r == HELD) return true;
            if (r == RETRY) continue;
            Map<String, Object> observed = readMeta();
            if (lockDirIsStale(observed)) {
                reclaimStale(observed);
                continue;
            }
            try {
                Thread.sleep((long) (POLL * 1000));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }

    /** Releases the lock only if this handle still owns it (token check); never touches someone else's lock. */
    public void release() {
        String tok = this.token;
        if (tok == null) return; // we do not hold this lock
        Map<String, Object> meta = readMeta();
        boolean owned = meta != null && tok.equals(meta.get("token"));
        this.token = null;
        if (!owned) {
            LOG.log(Level.WARNING, "[BEJSON_CORE] Lock {0} is no longer owned by this handle; not releasing", lockDir);
            return;
        }
        metaFile.delete();
        lockDir.delete();
    }

    @Override
    public void close() { release(); }

    public String getTarget() { return target; }
}
