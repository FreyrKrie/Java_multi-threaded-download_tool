import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.zip.*;

/**
 * 多线程下载工具
 * 支持断点续传、进度显示、多线程并发下载、代理、自定义请求头
 */
public class MultiThreadDownloader {

    private static final int DEFAULT_THREAD_COUNT = 4;
    private static final int BUFFER_SIZE = 8192;
    private static final int CONNECT_TIMEOUT = 10000;
    private static final int READ_TIMEOUT = 30000;
    private static final int MAX_RETRY = 3;
    private static final int PROXY_FAIL_THRESHOLD = 3;

    /** 配置与临时文件目录 */
    private static File CONFIG_DIR = null;
    private static File TEMP_DIR = null;

    // ================== 激进模式：UA 池 ==================

    /** 内置 User-Agent 池，覆盖主流浏览器与平台 */
    private static final String[] UA_POOL = {
        // Chrome on Windows
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36",
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36",
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
        // Chrome on macOS
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36",
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_5) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36",
        // Firefox on Windows
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:126.0) Gecko/20100101 Firefox/126.0",
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:125.0) Gecko/20100101 Firefox/125.0",
        // Firefox on macOS
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10.15; rv:126.0) Gecko/20100101 Firefox/126.0",
        // Firefox on Linux
        "Mozilla/5.0 (X11; Linux x86_64; rv:126.0) Gecko/20100101 Firefox/126.0",
        // Safari on macOS
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Safari/605.1.15",
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_5) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Safari/605.1.15",
        // Edge on Windows
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36 Edg/125.0.0.0",
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36 Edg/124.0.0.0",
        // Chrome on Linux
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36",
        // Opera on Windows
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36 OPR/110.0.0.0",
        // Mobile UAs (some sites serve mobile-friendly content)
        "Mozilla/5.0 (iPhone; CPU iPhone OS 17_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Mobile/15E148 Safari/604.1",
        "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.6422.53 Mobile Safari/537.36",
        "Mozilla/5.0 (iPad; CPU OS 17_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Mobile/15E148 Safari/604.1",
        // Legacy / less common
        "Mozilla/5.0 (Windows NT 10.0; WOW64; Trident/7.0; rv:11.0) like Gecko",
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/109.0.0.0 Safari/537.36"
    };

    /** Accept-Language 池，模拟不同地区用户 */
    private static final String[] LANGUAGE_POOL = {
        "en-US,en;q=0.9",
        "en-US,en;q=0.9,zh-CN;q=0.8,zh;q=0.7",
        "en-GB,en;q=0.9",
        "zh-CN,zh;q=0.9,en;q=0.8,en-US;q=0.7",
        "ja-JP,ja;q=0.9,en-US;q=0.8,en;q=0.7",
        "de-DE,de;q=0.9,en-US;q=0.8,en;q=0.7",
        "fr-FR,fr;q=0.9,en;q=0.8",
        "es-ES,es;q=0.9,en;q=0.8",
        "en-US,en;q=0.9,fr;q=0.8,de;q=0.7"
    };

    /** Accept-Encoding 池 */
    private static final String[] ENCODING_POOL = {
        "identity",
        "gzip, deflate",
        "gzip, deflate, br",
        "identity"
    };

    private final String urlStr;
    private final String savePath;
    private final int threadCount;
    private final AtomicLong downloadedBytes = new AtomicLong(0);
    private long fileSize;
    private long startTime;

    // 高级功能：自定义请求头
    private String userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private Map<String, String> customHeaders = new LinkedHashMap<>();
    private String cookie = null; // Cookie 字符串

    // 高级功能：代理
    private Proxy proxy = null; // Proxy.NO_PROXY 或自定义代理
    private String proxyUser = null;
    private String proxyPassword = null;

    // 高级功能：连接限制
    private long maxSegmentSize = 0; // 0 = 不限制，单次连接最大下载字节数

    // 激进模式
    private boolean aggressiveMode = false;
    private List<ProxyInfo> proxyPool = new ArrayList<>();
    private final Random random = new Random();
    private volatile int currentProxyIndex = 0;
    private int proxyFailThreshold = PROXY_FAIL_THRESHOLD;

    /** 分段状态跟踪 */
    private final List<SegmentStatus> segmentStatuses = Collections.synchronizedList(new ArrayList<>());
    /** 诊断日志（完整记录） */
    private final List<String> diagnosticsLog = Collections.synchronizedList(new ArrayList<>());

    // 控制标志
    private volatile boolean cancelled = false;
    private volatile boolean paused = false;
    private final Object pauseLock = new Object();

    /** 服务器不支持Range请求时，多线程退化为单线程的标志 */
    private final AtomicBoolean rangeNotSupported = new AtomicBoolean(false);
    /** 遇到403时是否已尝试过提权（防止无限重试） */
    private final AtomicBoolean escalated403 = new AtomicBoolean(false);
    /** 403提权是否成功 */
    private volatile boolean escalationSuccess = false;

    /** 下载开始时间戳（用于记录持久化） */
    private String downloadStartTimestamp = null;

    // 回调接口
    private DownloadListener listener;

    // ================== 代理信息（IP池） ==================

    /** 代理池条目 */
    public static class ProxyInfo {
        public final String host;
        public final int port;
        public final Proxy.Type type;
        public final String username;
        public final String password;
        public int failCount = 0;

        public ProxyInfo(String host, int port, Proxy.Type type, String username, String password) {
            this.host = host;
            this.port = port;
            this.type = type;
            this.username = username;
            this.password = password;
        }

        public ProxyInfo(String host, int port, Proxy.Type type) {
            this(host, port, type, null, null);
        }

        @Override
        public String toString() {
            return type + "://" + host + ":" + port;
        }
    }

    // ================== 分段状态（性能监控） ==================

    /** 单个分段下载的详细状态 */
    public static class SegmentStatus {
        public final int segmentId;
        public volatile long downloadedBytes;
        public volatile long totalBytes;
        public volatile long lastSpeed;
        public volatile String status; // "等待"/"连接中"/"下载中"/"重试中"/"完成"/"失败"
        public volatile int retryCount;
        public long lastUpdateTime;

        public SegmentStatus(int segmentId) {
            this.segmentId = segmentId;
            this.status = "等待";
            this.lastUpdateTime = System.currentTimeMillis();
        }

        /** 返回状态颜色指示: 0=灰(等待), 1=蓝(连接中), 2=绿(下载中), 3=黄(重试), 4=红(失败), 5=深绿(完成), 6=紫(403提权) */
        public int getColorCode() {
            switch (status) {
                case "完成": return 5;
                case "下载中": return 2;
                case "连接中": return 1;
                case "重试中": return 3;
                case "失败": return 4;
                case "403-提权中": return 6;
                default: return 0;
            }
        }
    }

    // ================== 代理测试结果 ==================

    /** 代理可用性测试结果 */
    public static class ProxyTestResult {
        public final ProxyInfo proxy;
        public final boolean reachable;
        public final long latencyMs;
        public final String error;

        public ProxyTestResult(ProxyInfo proxy, boolean reachable, long latencyMs, String error) {
            this.proxy = proxy;
            this.reachable = reachable;
            this.latencyMs = latencyMs;
            this.error = error;
        }

        @Override
        public String toString() {
            if (reachable) {
                return proxy.host + ":" + proxy.port + " ✓ " + latencyMs + "ms";
            } else {
                return proxy.host + ":" + proxy.port + " ✗ " + (error != null ? error : "不可达");
            }
        }
    }

    // ================== 连接质量测试结果 ==================

    /** 连接质量测试结果 */
    public static class ConnectionQuality {
        public final long fileSize;
        public final long testDurationMs;
        public final long bytesTransferred;
        public final long speedBps;
        public final int recommendedThreads;
        public final String latency;

        public ConnectionQuality(long fileSize, long testDurationMs, long bytesTransferred,
                                 long speedBps, int recommendedThreads, String latency) {
            this.fileSize = fileSize;
            this.testDurationMs = testDurationMs;
            this.bytesTransferred = bytesTransferred;
            this.speedBps = speedBps;
            this.recommendedThreads = recommendedThreads;
            this.latency = latency;
        }
    }

    // ================== 日志等级 ==================

    public enum LogLevel {
        INFO("ℹ"), WARN("⚠"), ERROR("❌");
        public final String icon;
        LogLevel(String icon) { this.icon = icon; }
    }

    // ================== 回调接口 ==================

    public interface DownloadListener {
        /** 下载开始 */
        default void onStart(long fileSize, int threadCount) {}
        /** 进度更新 */
        default void onProgress(long downloaded, long fileSize, long speed, String eta) {}
        /** 单个分段状态变化 */
        default void onSegmentState(int segmentId, String state) {}
        /** 分段详细信息（实时速度、已下载大小、连接状态） */
        default void onSegmentDetail(int segmentId, long downloaded, long total, long speed, String status) {}
        /** 日志消息（带等级） */
        default void onLog(LogLevel level, String message) {}
        /** 日志消息（默认 INFO） */
        default void onLog(String message) { onLog(LogLevel.INFO, message); }
        /** 下载完成 */
        default void onComplete(long totalTimeMs) {}
        /** 下载失败 */
        default void onError(String error) {}
        /** 合并文件 */
        default void onMerging() {}
        /** 单线程模式 */
        default void onSingleThreadMode(String reason) {}
        /** 模式切换（回退机制触发时通知） */
        default void onModeSwitch(String fromMode, String toMode, String reason) {}
        /** 队列中下一任务开始 */
        default void onQueueNext(int index, int total, String url, String fileName) {}
    }

    // ================== 构造器 ==================

    public MultiThreadDownloader(String urlStr, String savePath, int threadCount) {
        this.urlStr = urlStr;
        this.savePath = savePath;
        this.threadCount = Math.max(1, threadCount);
    }

    // ================== Setter 方法 ==================

    public MultiThreadDownloader setUserAgent(String userAgent) {
        if (userAgent != null && !userAgent.trim().isEmpty()) {
            this.userAgent = userAgent.trim();
        }
        return this;
    }

    public MultiThreadDownloader setCustomHeaders(Map<String, String> headers) {
        if (headers != null) {
            this.customHeaders = new LinkedHashMap<>(headers);
        }
        return this;
    }

    public MultiThreadDownloader addCustomHeader(String key, String value) {
        this.customHeaders.put(key, value);
        return this;
    }

    public MultiThreadDownloader setProxy(String host, int port) {
        if (host != null && !host.trim().isEmpty() && port > 0) {
            this.proxy = new Proxy(Proxy.Type.HTTP, new InetSocketAddress(host.trim(), port));
        }
        return this;
    }

    public MultiThreadDownloader setProxy(String host, int port, String user, String password) {
        setProxy(host, port);
        this.proxyUser = user;
        this.proxyPassword = password;
        return this;
    }

    public MultiThreadDownloader setProxyType(Proxy.Type type) {
        if (this.proxy != null && type != null) {
            this.proxy = new Proxy(type, this.proxy.address());
        }
        return this;
    }

    /** 设置 Cookie（整个 Cookie 字符串，格式: "key1=val1; key2=val2"） */
    public MultiThreadDownloader setCookie(String cookie) {
        this.cookie = (cookie != null && !cookie.trim().isEmpty()) ? cookie.trim() : null;
        return this;
    }

    /** 设置单次连接最大下载字节数（0 = 不限制，防止单连接占用过多带宽） */
    public MultiThreadDownloader setMaxSegmentSize(long bytes) {
        this.maxSegmentSize = Math.max(0, bytes);
        return this;
    }

    /** 设置代理失败阈值（某代理连续失败N次后切换） */
    public MultiThreadDownloader setProxyFailThreshold(int threshold) {
        this.proxyFailThreshold = Math.max(1, threshold);
        return this;
    }

    public MultiThreadDownloader setListener(DownloadListener listener) {
        this.listener = listener;
        return this;
    }

    // ================== 激进模式 Setter ==================

    /** 启用/禁用激进模式（尝试绕过检测 + IP 池轮换） */
    public MultiThreadDownloader setAggressiveMode(boolean enabled) {
        this.aggressiveMode = enabled;
        return this;
    }

    public boolean isAggressiveMode() {
        return aggressiveMode;
    }

    /** 添加单个代理到 IP 池 */
    public MultiThreadDownloader addProxyToPool(String host, int port, Proxy.Type type) {
        proxyPool.add(new ProxyInfo(host, port, type));
        return this;
    }

    /** 添加带认证的代理到 IP 池 */
    public MultiThreadDownloader addProxyToPool(String host, int port, Proxy.Type type, String user, String pass) {
        proxyPool.add(new ProxyInfo(host, port, type, user, pass));
        return this;
    }

    /**
     * 从文本解析代理池（格式：host:port 或 type:host:port 或 type:host:port:user:pass）
     */
    public MultiThreadDownloader setProxyPoolFromText(String proxyListText) {
        proxyPool.clear();
        if (proxyListText == null || proxyListText.trim().isEmpty()) return this;

        String[] lines = proxyListText.trim().split("\\n");
        for (String line : lines) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;

            String[] parts = line.split(":");
            try {
                if (parts.length == 2) {
                    proxyPool.add(new ProxyInfo(parts[0].trim(), Integer.parseInt(parts[1].trim()), Proxy.Type.HTTP));
                } else if (parts.length == 3) {
                    Proxy.Type type = "SOCKS".equalsIgnoreCase(parts[0].trim()) ? Proxy.Type.SOCKS : Proxy.Type.HTTP;
                    proxyPool.add(new ProxyInfo(parts[1].trim(), Integer.parseInt(parts[2].trim()), type));
                } else if (parts.length >= 4) {
                    Proxy.Type type = "SOCKS".equalsIgnoreCase(parts[0].trim()) ? Proxy.Type.SOCKS : Proxy.Type.HTTP;
                    proxyPool.add(new ProxyInfo(parts[1].trim(), Integer.parseInt(parts[2].trim()), type,
                            parts.length > 3 ? parts[3].trim() : null,
                            parts.length > 4 ? parts[4].trim() : null));
                }
            } catch (NumberFormatException e) {
                log("⚠ 无效的代理格式: " + line);
            }
        }
        log("IP 池加载了 " + proxyPool.size() + " 个代理");
        return this;
    }

    public int getProxyPoolSize() {
        return proxyPool.size();
    }

    // ================== 控制方法 ==================

    public void cancel() {
        this.cancelled = true;
        // 取消前保存当前状态，以便恢复
        saveResumeState();
        resume(); // 如果处于暂停状态，恢复以让线程退出
    }

    public void pause() {
        this.paused = true;
    }

    public void resume() {
        this.paused = false;
        synchronized (pauseLock) {
            pauseLock.notifyAll();
        }
    }

    public boolean isPaused() {
        return paused;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    // ================== 核心下载方法 ==================

    public void start() throws IOException {
        downloadStartTimestamp = DatabaseManager.nowTimestamp();
        // 重置403提权状态
        reset403Escalation();
        log("===================================");
        log("          多线程下载工具");
        log("===================================");
        log("下载地址: " + urlStr);
        log("保存路径: " + savePath);
        log("线程数量: " + threadCount);
        if (aggressiveMode) {
            log("激进模式: 已启用");
            log("User-Agent: 随机池（共 " + UA_POOL.length + " 个）");
            log("IP 池: " + proxyPool.size() + " 个代理");
        } else {
            if (proxy != null) {
                log("代理设置: " + proxy.type() + " " + proxy.address());
            }
            log("User-Agent: " + userAgent);
        }
        log("===================================");

        checkCancelled();

        // ===== 回退级联下载 =====
        boolean success = false;
        boolean partsPreserved = false;  // 标记是否有保留的分段文件（合并失败时不删）
        String currentMode = aggressiveMode ? "激进模式(多线程+IP轮换+UA随机化)" : "正常模式(多线程)";

        try {
            // Stage 0: 激进模式 / 正常多线程
            success = doMultiThreadDownload();
        } catch (IOException e) {
            if (cancelled) throw e;
            log("⚠ " + currentMode + " 失败: " + e.getMessage());
        }

        // 检查是否因合并失败导致返回 false（所有分段文件均已完成但合并失败）
        if (!success && areAllPartsComplete()) {
            partsPreserved = true;
            log(LogLevel.WARN, "检测到所有分段文件均已完成，说明下载已完成但合并失败");
            log(LogLevel.WARN, "跳过自动回退，请检查保存路径权限后手动重试");
        }

        // 只有下载阶段真正失败时才触发回退（分段文件不存在或不完整）
        if (!success && !partsPreserved) {
            // Stage 1: 如果激进模式失败，回退到正常多线程
            if (aggressiveMode) {
                if (listener != null) listener.onModeSwitch(currentMode, "正常模式(多线程)", "激进模式失败，回退至正常模式");
                log("🔄 回退至正常模式(多线程)...");
                currentMode = "正常模式(多线程)";
                aggressiveMode = false;
                resetDownloadState(true);
                try {
                    success = doMultiThreadDownload();
                } catch (IOException e) {
                    if (cancelled) throw e;
                    log("⚠ 正常模式(多线程) 失败: " + e.getMessage());
                }
            }

            // Stage 2: 回退至单线程
            if (!success) {
                if (listener != null) listener.onModeSwitch(currentMode, "单线程模式", "多线程失败，回退至单线程");
                log("🔄 回退至单线程模式...");
                currentMode = "单线程模式";
                resetDownloadState(true);
                try {
                    if (listener != null) listener.onSingleThreadMode("多线程失败，回退至单线程模式");
                    singleThreadDownload();
                    success = true;
                } catch (IOException e) {
                    if (cancelled) throw e;
                    log("⚠ 单线程模式 失败: " + e.getMessage());
                }
            }

            // Stage 3: 回退至无代理单线程
            if (!success && (proxy != null || !proxyPool.isEmpty() || aggressiveMode)) {
                if (listener != null) listener.onModeSwitch(currentMode, "无代理单线程", "尝试直连下载");
                log("🔄 回退至无代理单线程模式...");
                currentMode = "无代理单线程";
                aggressiveMode = false;
                this.proxy = null;
                this.proxyUser = null;
                this.proxyPassword = null;
                this.proxyPool.clear();
                resetDownloadState(true);
                try {
                    if (listener != null) listener.onSingleThreadMode("切换至无代理直连模式");
                    singleThreadDownload();
                    success = true;
                } catch (IOException e) {
                    if (cancelled) throw e;
                    log("⚠ 无代理单线程 失败: " + e.getMessage());
                }
            }
        }

        if (!success) {
            String err = "所有下载模式均失败，请检查网络连接或 URL 是否有效";
            log("❌ " + err);
            if (listener != null) listener.onError(err);
            saveFailureRecord(err);
            throw new IOException(err);
        }
    }

    /** 重置下载状态（回退时使用）
     * @param deletePartFiles true=删除所有 .part 分段文件，false=保留分段文件 */
    private void resetDownloadState(boolean deletePartFiles) {
        downloadedBytes.set(0);
        fileSize = 0;
        startTime = 0;
        cancelled = false;
        paused = false;
        rangeNotSupported.set(false);
        reset403Escalation();  // 回退时重置403提权状态，允许新阶段重新尝试
        segmentStatuses.clear();
        if (deletePartFiles) {
            for (int i = 0; i < threadCount; i++) {
                File f = new File(savePath + ".part" + i);
                if (f.exists()) f.delete();
            }
        }
    }

    /** 检查是否所有分段文件都已完成（大小与期望一致） */
    private boolean areAllPartsComplete() {
        if (fileSize <= 0) return false;
        long partSize = fileSize / threadCount;
        long remainSize = fileSize % threadCount;
        for (int i = 0; i < threadCount; i++) {
            File f = new File(savePath + ".part" + i);
            long expectedSize = partSize + (i < remainSize ? 1 : 0);
            if (!f.exists() || f.length() < expectedSize) return false;
        }
        return true;
    }

    /** 检查是否存在至少一个有效的分段文件（用于判断是下载失败还是合并失败） */
    private boolean hasExistingPartFiles() {
        for (int i = 0; i < threadCount; i++) {
            File f = new File(savePath + ".part" + i);
            if (f.exists() && f.length() > 0) return true;
        }
        return false;
    }

    // ================== 工具方法 ==================

    /** 执行多线程下载（返回是否成功） */
    private boolean doMultiThreadDownload() throws IOException {
        // 1. 获取文件大小并检查服务器是否支持 Range
        fileSize = getFileSize();
        if (fileSize <= 0) {
            String reason = "无法获取文件大小或服务器不支持分段下载";
            log("⚠ " + reason + "，使用单线程模式...");
            if (listener != null) listener.onSingleThreadMode(reason);
            singleThreadDownload();
            return true; // 单线程已完成，视为成功
        }

        log("文件大小: " + formatFileSize(fileSize));
        if (listener != null) listener.onStart(fileSize, threadCount);

        // 保存恢复状态，支持断电续传
        saveResumeState();

        checkCancelled();

        // 2. 为每个线程分配下载区间
        long partSize = fileSize / threadCount;
        // 单次连接大小限制
        if (maxSegmentSize > 0 && partSize > maxSegmentSize) {
            partSize = maxSegmentSize;
            log("单次连接限制: " + formatFileSize(maxSegmentSize));
        }
        long remainSize = fileSize % threadCount;

        List<DownloadTask> tasks = new ArrayList<>();
        long offset = 0;
        for (int i = 0; i < threadCount; i++) {
            long currentPartSize = partSize + (i < remainSize ? 1 : 0);
            long start = offset;
            long end = offset + currentPartSize - 1;
            offset = end + 1;

            File tempFile = new File(savePath + ".part" + i);
            long alreadyDownloaded = tempFile.exists() ? tempFile.length() : 0;

            if (alreadyDownloaded >= currentPartSize) {
                downloadedBytes.addAndGet(currentPartSize);
                continue;
            }

            tasks.add(new DownloadTask(i, start, end, alreadyDownloaded, tempFile));
        }

        if (tasks.isEmpty()) {
            log("所有分段已下载完成，直接合并文件...");
            if (listener != null) listener.onMerging();
            if (mergeFiles(savePath)) {
                long elapsed = System.currentTimeMillis() - startTime;
                long actualSize = new File(savePath).length();
                log("✅ 下载完成！文件已保存至: " + savePath);
                log("  大小: " + formatFileSize(actualSize));
                log("  耗时: " + formatTime(elapsed));
                if (listener != null) listener.onComplete(elapsed);
                saveSuccessRecord(elapsed, actualSize);
                return true;
            } else {
                log(LogLevel.ERROR, "合并失败，分段文件已保留");
                saveFailureRecord("合并失败");
                return false;
            }
        }

        // 3. 启动进度监控
        startTime = System.currentTimeMillis();
        ScheduledExecutorService progressMonitor = Executors.newSingleThreadScheduledExecutor();
        progressMonitor.scheduleAtFixedRate(this::notifyProgress, 0, 500, TimeUnit.MILLISECONDS);

        // 4. 线程池执行下载任务
        ExecutorService executor = Executors.newFixedThreadPool(Math.min(tasks.size(), threadCount));
        List<Future<Boolean>> futures = new ArrayList<>();
        for (DownloadTask task : tasks) {
            futures.add(executor.submit(task));
        }

        // 5. 等待所有任务完成
        boolean success = true;
        for (Future<Boolean> future : futures) {
            try {
                if (!future.get()) {
                    success = false;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                success = false;
            } catch (ExecutionException e) {
                success = false;
                log("❌ 线程执行异常: " + e.getCause().getMessage());
            }
        }

        executor.shutdown();
        progressMonitor.shutdownNow();

        checkCancelled();

        // 最终进度通知
        notifyProgress();

        // 6. 合并文件（如果服务器不支持Range，文件已直接写入，跳过合并）
        if (rangeNotSupported.get()) {
            // 文件已经在 doDownload 中直接写入 savePath，无需合并
            long elapsed = System.currentTimeMillis() - startTime;
            long actualSize = new File(savePath).length();
            log("✅ 下载完成！（服务器不支持分段，使用单线程直写）");
            log("  文件: " + savePath);
            log("  大小: " + formatFileSize(actualSize));
            log("  耗时: " + formatTime(elapsed));
            if (listener != null) listener.onComplete(elapsed);
            saveSuccessRecord(elapsed, actualSize);
            return true;
        }

        if (success) {
            if (listener != null) listener.onMerging();
            if (mergeFiles(savePath)) {
                long elapsed = System.currentTimeMillis() - startTime;
                long actualSize = new File(savePath).length();
                log("✅ 下载完成！");
                log("  文件: " + savePath);
                log("  大小: " + formatFileSize(actualSize));
                log("  耗时: " + formatTime(elapsed));
                if (listener != null) listener.onComplete(elapsed);
                saveSuccessRecord(elapsed, actualSize);
                return true;
            } else {
                log(LogLevel.ERROR, "合并失败，分段文件已保留");
                saveFailureRecord("分段下载完成但合并失败");
                return false;
            }
        } else {
            log("❌ 多线程下载失败，部分分段出错");
            log("  分段文件已保留，可稍后重试续传");
            saveFailureRecord("多线程下载失败，部分分段出错");
            return false;
        }
    }

    private void log(String msg) {
        log(LogLevel.INFO, msg);
    }

    private void log(LogLevel level, String msg) {
        // 记录到诊断日志
        String entry = "[" + LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))
                + " " + level.name() + "] " + msg;
        diagnosticsLog.add(entry);
        if (listener != null) {
            listener.onLog(level, msg);
        } else {
            System.out.println(level.icon + " " + msg);
        }
    }

    private void notifyProgress() {
        if (listener != null) {
            long downloaded = downloadedBytes.get();
            long elapsed = System.currentTimeMillis() - startTime;
            long speed = elapsed > 0 ? (downloaded * 1000) / elapsed : 0;
            long remaining = Math.max(0, fileSize - downloaded);
            long eta = speed > 0 ? (remaining / speed) : 0;
            listener.onProgress(downloaded, fileSize, speed, formatTime(eta * 1000));
        }
    }

    private void checkCancelled() throws IOException {
        if (cancelled) {
            throw new IOException("下载已取消");
        }
    }

    private void checkPaused() {
        synchronized (pauseLock) {
            while (paused && !cancelled) {
                try {
                    pauseLock.wait();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    // ================== 配置/临时文件目录 ==================

    /** 初始化并返回 config 目录 */
    public static synchronized File getConfigDir() {
        if (CONFIG_DIR == null) {
            CONFIG_DIR = new File(System.getProperty("user.dir"), "config");
            if (!CONFIG_DIR.exists()) CONFIG_DIR.mkdirs();
        }
        return CONFIG_DIR;
    }

    /** 初始化并返回 temp 目录 */
    public static synchronized File getTempDir() {
        if (TEMP_DIR == null) {
            TEMP_DIR = new File(System.getProperty("user.dir"), "temp");
            if (!TEMP_DIR.exists()) TEMP_DIR.mkdirs();
        }
        return TEMP_DIR;
    }

    /** 确保 config/ 和 temp/ 目录存在 */
    public static void ensureDirectories() {
        getConfigDir();
        getTempDir();
        // 创建 .gitkeep 以保留空目录
        try {
            new File(getConfigDir(), ".gitkeep").createNewFile();
            new File(getTempDir(), ".gitkeep").createNewFile();
        } catch (IOException ignored) {}
    }

    // ================== 代理可用性测试 ==================

    /** 测试单个代理的可用性与延迟 */
    public static ProxyTestResult testProxy(ProxyInfo pi) {
        long start = System.currentTimeMillis();
        Socket socket = null;
        try {
            Proxy proxy = new Proxy(pi.type, new InetSocketAddress(pi.host, pi.port));
            socket = new Socket(proxy);
            socket.connect(new InetSocketAddress("www.baidu.com", 80), 5000);
            long latency = System.currentTimeMillis() - start;
            return new ProxyTestResult(pi, true, latency, null);
        } catch (Exception e) {
            long latency = System.currentTimeMillis() - start;
            return new ProxyTestResult(pi, false, latency, e.getMessage());
        } finally {
            if (socket != null) try { socket.close(); } catch (IOException ignored) {}
        }
    }

    /** 测试代理池中所有代理 */
    public static List<ProxyTestResult> testAllProxies(List<ProxyInfo> pool) {
        List<ProxyTestResult> results = new ArrayList<>();
        for (ProxyInfo pi : pool) {
            results.add(testProxy(pi));
        }
        return results;
    }

    /** 从池中移除失败代理 */
    public static List<ProxyInfo> filterValidProxies(List<ProxyInfo> pool) {
        List<ProxyInfo> valid = new ArrayList<>();
        for (ProxyInfo pi : pool) {
            ProxyTestResult result = testProxy(pi);
            if (result.reachable) {
                pi.failCount = 0;
                valid.add(pi);
            }
        }
        return valid;
    }

    // ================== 连接质量测试（测速） ==================

    /**
     * 下载前测速，推荐最佳线程数
     * 下载 ~256KB 数据测试速度，根据速度推荐线程数
     */
    public ConnectionQuality testConnectionQuality(String urlStr) {
        long start = System.currentTimeMillis();
        long bytesTransferred = 0;
        String latencyStr = "N/A";
        HttpURLConnection conn = null;
        InputStream in = null;

        try {
            URL url = new URL(urlStr);
            // 先测延迟
            long pingStart = System.nanoTime();
            conn = (HttpURLConnection) url.openConnection();
            if (proxy != null) {
                conn = (HttpURLConnection) url.openConnection(proxy);
            }
            conn.setRequestMethod("HEAD");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            conn.setRequestProperty("User-Agent", userAgent);
            conn.connect();
            long pingNs = System.nanoTime() - pingStart;
            latencyStr = pingNs / 1_000_000 + "ms";
            long fileSize = conn.getContentLengthLong();
            conn.disconnect();

            // 下载一小段数据测速
            conn = (HttpURLConnection) url.openConnection();
            if (proxy != null) {
                conn = (HttpURLConnection) url.openConnection(proxy);
            }
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);
            conn.setRequestProperty("User-Agent", userAgent);
            if (fileSize > 0) {
                conn.setRequestProperty("Range", "bytes=0-" + Math.min(262143, fileSize - 1)); // 最多256KB
            }
            conn.connect();

            in = conn.getInputStream();
            byte[] buf = new byte[8192];
            int len;
            long testStart = System.currentTimeMillis();
            while ((len = in.read(buf)) != -1) {
                bytesTransferred += len;
                if (bytesTransferred >= 262144) break; // 256KB 足够
                if (System.currentTimeMillis() - testStart > 3000) break; // 最多测3秒
            }

            long testDuration = Math.max(System.currentTimeMillis() - testStart, 1);
            long speedBps = (bytesTransferred * 1000) / testDuration;

            // 根据速度推荐线程数
            int recommended;
            if (speedBps < 50 * 1024) recommended = 1;        // <50KB/s -> 1线程
            else if (speedBps < 200 * 1024) recommended = 2;   // <200KB/s -> 2线程
            else if (speedBps < 500 * 1024) recommended = 4;   // <500KB/s -> 4线程
            else if (speedBps < 2 * 1024 * 1024) recommended = 8; // <2MB/s -> 8线程
            else recommended = 16;                               // >=2MB/s -> 16线程

            return new ConnectionQuality(fileSize, testDuration, bytesTransferred, speedBps, recommended, latencyStr);

        } catch (Exception e) {
            return new ConnectionQuality(-1, System.currentTimeMillis() - start, bytesTransferred, 0, 2, latencyStr);
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) {}
            if (conn != null) conn.disconnect();
        }
    }

    // ================== 诊断导出 ==================

    /** 获取分段状态列表 */
    public List<SegmentStatus> getSegmentStatuses() {
        synchronized (segmentStatuses) {
            return new ArrayList<>(segmentStatuses);
        }
    }

    /** 获取完整诊断日志 */
    public List<String> getDiagnosticsLog() {
        synchronized (diagnosticsLog) {
            return new ArrayList<>(diagnosticsLog);
        }
    }

    /** 导出完整诊断包到文件 */
    public File exportDiagnostics() throws IOException {
        ensureDirectories();
        String ts = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
        File diagFile = new File(getTempDir(), "diagnostics_" + ts + ".zip");

        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(diagFile))) {
            // 1. 诊断日志
            zos.putNextEntry(new ZipEntry("diagnostics.log"));
            StringBuilder sb = new StringBuilder();
            sb.append("=== 诊断报告 ===\n");
            sb.append("生成时间: ").append(LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)).append("\n");
            sb.append("下载URL: ").append(urlStr).append("\n");
            sb.append("保存路径: ").append(savePath).append("\n");
            sb.append("线程数: ").append(threadCount).append("\n");
            sb.append("激进模式: ").append(aggressiveMode).append("\n");
            sb.append("代理池大小: ").append(proxyPool.size()).append("\n");
            sb.append("\n=== 详细日志 ===\n");
            for (String entry : diagnosticsLog) {
                sb.append(entry).append("\n");
            }
            byte[] logBytes = sb.toString().getBytes(StandardCharsets.UTF_8);
            zos.write(logBytes);
            zos.closeEntry();

            // 2. 分段状态
            zos.putNextEntry(new ZipEntry("segment_status.txt"));
            StringBuilder ss = new StringBuilder();
            ss.append("分段ID\t状态\t已下载\t总大小\t速度\t重试次数\n");
            for (SegmentStatus st : getSegmentStatuses()) {
                ss.append(st.segmentId).append("\t")
                  .append(st.status).append("\t")
                  .append(formatFileSize(st.downloadedBytes)).append("\t")
                  .append(formatFileSize(st.totalBytes)).append("\t")
                  .append(formatFileSize(st.lastSpeed)).append("/s\t")
                  .append(st.retryCount).append("\n");
            }
            byte[] ssBytes = ss.toString().getBytes(StandardCharsets.UTF_8);
            zos.write(ssBytes);
            zos.closeEntry();

            // 3. 配置信息
            zos.putNextEntry(new ZipEntry("config.txt"));
            StringBuilder cfg = new StringBuilder();
            cfg.append("URL: ").append(urlStr).append("\n");
            cfg.append("User-Agent: ").append(userAgent).append("\n");
            cfg.append("Cookie: ").append(cookie != null ? "(已设置)" : "未设置").append("\n");
            cfg.append("代理: ").append(proxy != null ? proxy.toString() : "未设置").append("\n");
            cfg.append("代理池: ").append(proxyPool.size()).append("个代理\n");
            cfg.append("激进模式: ").append(aggressiveMode).append("\n");
            cfg.append("单连接限制: ").append(maxSegmentSize > 0 ? formatFileSize(maxSegmentSize) : "不限制").append("\n");
            cfg.append("自定义请求头: ").append(customHeaders.size()).append("个\n");
            for (Map.Entry<String, String> e : customHeaders.entrySet()) {
                cfg.append("  ").append(e.getKey()).append(": ").append(e.getValue()).append("\n");
            }
            byte[] cfgBytes = cfg.toString().getBytes(StandardCharsets.UTF_8);
            zos.write(cfgBytes);
            zos.closeEntry();
        }

        log(LogLevel.INFO, "诊断包已导出: " + diagFile.getAbsolutePath());
        return diagFile;
    }

    private long getFileSize() throws IOException {
        HttpURLConnection conn = null;
        try {
            conn = openConnection(urlStr, false);
            conn.connect();
            int responseCode = conn.getResponseCode();
            if (responseCode != HttpURLConnection.HTTP_OK) {
                return -1;
            }
            return conn.getContentLengthLong();
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private HttpURLConnection openConnection(String urlStr, boolean range) throws IOException {
        URL url = new URL(urlStr);
        HttpURLConnection conn;

        // 激进模式：从 IP 池轮换代理
        Proxy effectiveProxy = null;
        String effectiveProxyUser = null;
        String effectiveProxyPassword = null;

        if (aggressiveMode && !proxyPool.isEmpty()) {
            ProxyInfo pi = getNextProxy();
            if (pi != null) {
                effectiveProxy = new Proxy(pi.type, new InetSocketAddress(pi.host, pi.port));
                effectiveProxyUser = pi.username;
                effectiveProxyPassword = pi.password;
            }
        } else if (proxy != null) {
            effectiveProxy = this.proxy;
            effectiveProxyUser = this.proxyUser;
            effectiveProxyPassword = this.proxyPassword;
        }

        if (effectiveProxy != null) {
            conn = (HttpURLConnection) url.openConnection(effectiveProxy);
        } else {
            conn = (HttpURLConnection) url.openConnection();
        }

        conn.setRequestMethod("GET");
        conn.setConnectTimeout(CONNECT_TIMEOUT);
        conn.setReadTimeout(READ_TIMEOUT);

        // 激进模式：随机化请求头
        if (aggressiveMode) {
            // 随机 UA
            conn.setRequestProperty("User-Agent", randomUA());
            // 随机 Accept
            conn.setRequestProperty("Accept", randomAccept());
            // 随机 Accept-Language
            conn.setRequestProperty("Accept-Language", randomLanguage());
            // 随机 Accept-Encoding
            conn.setRequestProperty("Accept-Encoding", randomEncoding());
            // 随机 Cache-Control
            conn.setRequestProperty("Cache-Control", randomCacheControl());
            // DNT 随机开启
            conn.setRequestProperty("DNT", random.nextBoolean() ? "1" : "0");
            // Sec-Fetch 系列（模拟浏览器）
            conn.setRequestProperty("Sec-Fetch-Dest", "document");
            conn.setRequestProperty("Sec-Fetch-Mode", "navigate");
            conn.setRequestProperty("Sec-Fetch-Site", "none");
            conn.setRequestProperty("Sec-Fetch-User", "?1");
            // Upgrade-Insecure-Requests
            conn.setRequestProperty("Upgrade-Insecure-Requests", "1");
        } else {
            // 正常模式
            conn.setRequestProperty("User-Agent", userAgent);
            conn.setRequestProperty("Accept", "*/*");
            conn.setRequestProperty("Accept-Encoding", "identity");
        }

        // 设置自定义请求头（激进模式下也可能覆盖随机值）
        for (Map.Entry<String, String> entry : customHeaders.entrySet()) {
            conn.setRequestProperty(entry.getKey(), entry.getValue());
        }

        // 设置 Cookie
        if (cookie != null && !cookie.isEmpty()) {
            conn.setRequestProperty("Cookie", cookie);
        }

        if (range) {
            conn.setRequestProperty("Connection", "keep-alive");
        }

        // 代理认证
        if (effectiveProxyUser != null && effectiveProxyPassword != null && !effectiveProxyUser.isEmpty()) {
            String auth = effectiveProxyUser + ":" + effectiveProxyPassword;
            String encoded = Base64.getEncoder().encodeToString(auth.getBytes("UTF-8"));
            conn.setRequestProperty("Proxy-Authorization", "Basic " + encoded);
        }

        return conn;
    }

    // ================== 激进模式：随机值生成 ==================

    private String randomUA() {
        return UA_POOL[random.nextInt(UA_POOL.length)];
    }

    private String randomAccept() {
        String[] accepts = {
            "text/html,application/xhtml+xml,application/xml;q=0.9,image/webp,*/*;q=0.8",
            "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
            "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            "text/html,application/xhtml+xml,application/xml;q=0.9,image/webp,image/apng,*/*;q=0.8",
            "*/*"
        };
        return accepts[random.nextInt(accepts.length)];
    }

    private String randomLanguage() {
        return LANGUAGE_POOL[random.nextInt(LANGUAGE_POOL.length)];
    }

    private String randomEncoding() {
        return ENCODING_POOL[random.nextInt(ENCODING_POOL.length)];
    }

    private String randomCacheControl() {
        String[] caches = {
            "no-cache",
            "max-age=0",
            "no-store",
            "no-cache, no-store, must-revalidate"
        };
        return caches[random.nextInt(caches.length)];
    }

    /** IP 池轮换：简单轮询 + 跳过失败次数过多的代理 */
    private synchronized ProxyInfo getNextProxy() {
        if (proxyPool.isEmpty()) return null;
        for (int i = 0; i < proxyPool.size(); i++) {
            currentProxyIndex = (currentProxyIndex + 1) % proxyPool.size();
            ProxyInfo pi = proxyPool.get(currentProxyIndex);
            if (pi.failCount < proxyFailThreshold) {
                return pi;
            }
        }
        // 所有代理都失败过，重置计数
        for (ProxyInfo pi : proxyPool) {
            pi.failCount = 0;
        }
        return proxyPool.isEmpty() ? null : proxyPool.get(0);
    }

    /** 记录代理失败（用于自动切换） */
    private synchronized void markProxyFailed(ProxyInfo pi) {
        if (pi != null) {
            pi.failCount++;
            if (pi.failCount >= proxyFailThreshold) {
                log(LogLevel.WARN, "代理 " + pi.host + ":" + pi.port + " 连续失败" + pi.failCount + "次，已标记为不可用");
            }
        }
    }

    /**
     * 403 Forbidden 提权：尝试提升请求权限以绕过限制
     * 策略：1. 升级请求头为完整浏览器指纹  2. 切换代理  3. 添加 Referer
     * @return true 表示提权已执行（无论成功与否），false 表示无法提权
     */
    private boolean try403Escalation(int segmentId) {
        if (escalated403.compareAndSet(false, true)) {
            log(LogLevel.WARN, "⚠ 收到 403 Forbidden，开始尝试提权...");
            
            boolean didSomething = false;
            
            // 策略1: 如果未开启激进模式，尝试启用浏览器指纹
            if (!aggressiveMode) {
                log(LogLevel.INFO, "[提权] 启用完整浏览器指纹...");
                aggressiveMode = true;  // 启用激进模式获取更好的UA和Sec-Fetch头部
                didSomething = true;
            }
            
            // 策略2: 切换代理（如果代理池存在）
            if (!proxyPool.isEmpty() && aggressiveMode) {
                ProxyInfo nextProxy = getNextProxy();
                if (nextProxy != null) {
                    log(LogLevel.INFO, "[提权] 切换至新代理: " + nextProxy.host + ":" + nextProxy.port);
                    didSomething = true;
                }
            }
            
            // 策略3: 如果缺少 Referer，尝试自动添加
            if (!customHeaders.containsKey("Referer") && !customHeaders.containsKey("referer")) {
                try {
                    URL u = new URL(urlStr);
                    String referer = u.getProtocol() + "://" + u.getHost();
                    customHeaders.put("Referer", referer);
                    log(LogLevel.INFO, "[提权] 添加 Referer: " + referer);
                    didSomething = true;
                } catch (Exception e) {
                    // 忽略 URL 解析失败
                }
            }
            
            if (!didSomething) {
                log(LogLevel.WARN, "[提权] 无可用的提权策略，已使用全部手段");
            } else {
                log(LogLevel.INFO, "[提权] 提权完成，将在下次重试时生效");
            }
            
            return true;
        }
        return false; // 已经尝试过提权
    }
    
    /** 重置403提权状态（新下载任务时调用） */
    private void reset403Escalation() {
        escalated403.set(false);
        escalationSuccess = false;
    }

    /** 激进模式：重试间隔加入随机延迟 */
    private void aggressiveRetryDelay(int retryCount) {
        if (!aggressiveMode) return;
        try {
            // 指数退避 + 随机抖动: 1s-5s
            long base = Math.min(1000L * (retryCount + 1), 4000L);
            long jitter = random.nextInt(1000);
            Thread.sleep(base + jitter);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * 单线程回退模式
     */
    private void singleThreadDownload() throws IOException {
        HttpURLConnection conn = null;
        InputStream in = null;
        FileOutputStream out = null;

        try {
            conn = openConnection(urlStr, false);
            conn.connect();

            fileSize = conn.getContentLengthLong();
            if (fileSize > 0) {
                startTime = System.currentTimeMillis();
                if (listener != null) listener.onStart(fileSize, 1);
                ScheduledExecutorService monitor = Executors.newSingleThreadScheduledExecutor();
                monitor.scheduleAtFixedRate(this::notifyProgress, 0, 500, TimeUnit.MILLISECONDS);

                in = conn.getInputStream();
                out = new FileOutputStream(savePath);
                byte[] buffer = new byte[BUFFER_SIZE];
                int len;
                while ((len = in.read(buffer)) != -1) {
                    checkPaused();
                    checkCancelled();
                    out.write(buffer, 0, len);
                    downloadedBytes.addAndGet(len);
                }

                monitor.shutdownNow();
                notifyProgress();
                long elapsed = System.currentTimeMillis() - startTime;
                log("✅ 下载完成！文件已保存至: " + savePath);
                if (listener != null) listener.onComplete(elapsed);
                saveSuccessRecord(elapsed, new File(savePath).length());
            } else {
                log("无法获取文件大小，直接下载...");
                in = conn.getInputStream();
                out = new FileOutputStream(savePath);
                byte[] buffer = new byte[BUFFER_SIZE];
                int len;
                while ((len = in.read(buffer)) != -1) {
                    checkPaused();
                    checkCancelled();
                    out.write(buffer, 0, len);
                }
                log("✅ 下载完成！文件已保存至: " + savePath);
                saveSuccessRecord(System.currentTimeMillis() - startTime, new File(savePath).length());
            }
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) {}
            if (out != null) try { out.close(); } catch (IOException ignored) {}
            if (conn != null) conn.disconnect();
        }
    }

    /**
     * 合并所有分段文件
     * 遍历所有分段索引（0 到 threadCount-1），将存在的 .part 文件按序合并到输出文件。
     * 失败时保留所有分段文件，以便重试。
     * @return true 表示合并成功，false 表示失败（分段文件已保留）
     */
    private boolean mergeFiles(String outputPath) {
        File merged = new File(outputPath);

        // 确保父目录存在
        File parentDir = merged.getParentFile();
        if (parentDir != null && !parentDir.exists()) {
            if (!parentDir.mkdirs()) {
                log(LogLevel.ERROR, "无法创建目标目录: " + parentDir.getAbsolutePath());
                return false;
            }
            log("已创建目标目录: " + parentDir.getAbsolutePath());
        }

        // 收集所有存在的分段文件（按索引排序）
        List<File> partFiles = new ArrayList<>();
        List<Integer> missingParts = new ArrayList<>();
        for (int i = 0; i < threadCount; i++) {
            File partFile = new File(savePath + ".part" + i);
            if (partFile.exists() && partFile.length() > 0) {
                partFiles.add(partFile);
            } else {
                missingParts.add(i);
            }
        }

        if (partFiles.isEmpty()) {
            log(LogLevel.ERROR, "所有分段文件均不存在，无法合并");
            return false;
        }

        if (!missingParts.isEmpty()) {
            log(LogLevel.WARN, "以下分段缺失: " + missingParts + "，将仅合并已有分段");
        }

        log("正在合并 " + partFiles.size() + " 个分段文件...");
        long totalMerged = 0;
        int mergedCount = 0;
        List<File> mergedParts = new ArrayList<>(); // 记录已合并的分段（用于失败回滚）

        try (FileOutputStream fos = new FileOutputStream(merged);
             BufferedOutputStream bos = new BufferedOutputStream(fos)) {
            byte[] buffer = new byte[BUFFER_SIZE * 4];
            for (File partFile : partFiles) {
                try (FileInputStream fis = new FileInputStream(partFile);
                     BufferedInputStream bis = new BufferedInputStream(fis)) {
                    int len;
                    while ((len = bis.read(buffer)) != -1) {
                        bos.write(buffer, 0, len);
                        totalMerged += len;
                    }
                } catch (IOException e) {
                    log(LogLevel.ERROR, "读取分段文件失败: " + partFile.getName() + " - " + e.getMessage());
                    log(LogLevel.WARN, "合并中断，已合并的分段文件已删除，未合并的保留在原位");
                    // 删除已成功合并的分段（它们的数据已写入输出文件）
                    for (File f : mergedParts) {
                        f.delete();
                    }
                    // 删除不完整的输出文件（fos 由 try-with-resources 自动关闭）
                    merged.delete();
                    return false;
                }
                mergedParts.add(partFile);
                // 合并成功后才删除分段文件
                if (!partFile.delete()) {
                    log(LogLevel.WARN, "无法删除临时文件: " + partFile.getName());
                }
                mergedCount++;
            }
        } catch (IOException e) {
            log(LogLevel.ERROR, "写入输出文件失败: " + e.getMessage());
            log(LogLevel.WARN, "分段文件已保留，可重试合并");
            // 删除不完整的输出文件
            merged.delete();
            return false;
        }

        log("合并完成！共合并 " + mergedCount + " 个分段，累计 " + formatFileSize(totalMerged));
        return true;
    }

    // ================== 格式化工具 ==================

    public static String formatFileSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format("%.1f MB", bytes / (1024.0 * 1024));
        return String.format("%.2f GB", bytes / (1024.0 * 1024 * 1024));
    }

    public static String formatTimeStatic(long millis) {
        long totalSecs = millis / 1000;
        if (totalSecs < 60) return totalSecs + "秒";
        long mins = totalSecs / 60;
        long secs = totalSecs % 60;
        if (mins < 60) return mins + "分" + secs + "秒";
        long hours = mins / 60;
        mins %= 60;
        return hours + "时" + mins + "分" + secs + "秒";
    }

    private String formatTime(long millis) {
        return formatTimeStatic(millis);
    }

    // ================== 持久化辅助方法 ==================

    /** 保存下载成功的记录 */
    private void saveSuccessRecord(long elapsedMs, long actualFileSize) {
        try {
            String fileName = new File(savePath).getName();
            DatabaseManager.DownloadRecord record = new DatabaseManager.DownloadRecord(
                    0, urlStr, fileName, savePath, actualFileSize,
                    "完成", threadCount, aggressiveMode,
                    downloadStartTimestamp != null ? downloadStartTimestamp : DatabaseManager.nowTimestamp(),
                    elapsedMs, null
            );
            DatabaseManager.saveDownloadRecord(record);
            DatabaseManager.deleteResumeState();
        } catch (Exception e) {
            log(LogLevel.WARN, "保存下载记录失败: " + e.getMessage());
        }
    }

    /** 保存下载失败的记录 */
    private void saveFailureRecord(String errorMsg) {
        try {
            String fileName = new File(savePath).getName();
            DatabaseManager.DownloadRecord record = new DatabaseManager.DownloadRecord(
                    0, urlStr, fileName, savePath, 0,
                    "失败", threadCount, aggressiveMode,
                    downloadStartTimestamp != null ? downloadStartTimestamp : DatabaseManager.nowTimestamp(),
                    System.currentTimeMillis() - startTime, errorMsg
            );
            DatabaseManager.saveDownloadRecord(record);
        } catch (Exception e) {
            log(LogLevel.WARN, "保存失败记录失败: " + e.getMessage());
        }
    }

    /** 保存恢复状态（用于断点续传） */
    private void saveResumeState() {
        if (fileSize <= 0) return; // 文件大小未确定，无法计算分段区间，跳过保存
        try {
            List<DatabaseManager.PartResumeInfo> parts = new ArrayList<>();
            for (int i = 0; i < threadCount; i++) {
                File partFile = new File(savePath + ".part" + i);
                if (partFile.exists()) {
                    long start = i * (fileSize / threadCount);
                    long end = (i == threadCount - 1) ? fileSize - 1 : start + (fileSize / threadCount) - 1;
                    parts.add(new DatabaseManager.PartResumeInfo(i, start, end,
                            partFile.length(), partFile.getAbsolutePath()));
                }
            }
            String proxyHost = null;
            int proxyPort = 0;
            if (proxy != null && proxy.address() instanceof InetSocketAddress) {
                InetSocketAddress addr = (InetSocketAddress) proxy.address();
                proxyHost = addr.getHostString();
                proxyPort = addr.getPort();
            }
            DatabaseManager.ResumeState state = new DatabaseManager.ResumeState(
                    urlStr, savePath, threadCount, fileSize, downloadedBytes.get(),
                    userAgent, cookie, aggressiveMode, proxyHost, proxyPort, parts
            );
            DatabaseManager.saveResumeState(state);
        } catch (Exception e) {
            // 静默失败，不影响主流程
        }
    }

    // ================== 下载任务（内部类） ==================

    class DownloadTask implements Callable<Boolean> {
        private final int id;
        private final long startPos;
        private final long endPos;
        private final long alreadyDownloaded;
        private final File tempFile;

        DownloadTask(int id, long startPos, long endPos, long alreadyDownloaded, File tempFile) {
            this.id = id;
            this.startPos = startPos;
            this.endPos = endPos;
            this.alreadyDownloaded = alreadyDownloaded;
            this.tempFile = tempFile;
        }

        @Override
        public Boolean call() {
            SegmentStatus segStatus = new SegmentStatus(id);
            segStatus.totalBytes = endPos - startPos + 1;
            segStatus.status = "连接中";
            segmentStatuses.add(segStatus);
            if (listener != null) listener.onSegmentState(id, "连接中");
            if (listener != null) listener.onSegmentDetail(id, 0, segStatus.totalBytes, 0, "连接中");

            long segStartTime = System.currentTimeMillis();
            ProxyInfo lastFailedProxy = null;

            for (int retry = 0; retry <= MAX_RETRY; retry++) {
                try {
                    segStatus.status = "下载中";
                    segStatus.retryCount = retry;
                    if (listener != null) listener.onSegmentState(id, "下载中");
                    if (listener != null) listener.onSegmentDetail(id, segStatus.downloadedBytes,
                            segStatus.totalBytes, segStatus.lastSpeed, "下载中");

                    boolean result = doDownload(retry, segStatus);
                    if (result) {
                        // 保持 doDownload 中已设置的状态（如"跳过"），不要无条件覆盖为"完成"
                        if (!"跳过".equals(segStatus.status)) {
                            segStatus.status = "完成";
                        }
                        segStatus.lastUpdateTime = System.currentTimeMillis();
                        long elapsed = Math.max(System.currentTimeMillis() - segStartTime, 1);
                        segStatus.lastSpeed = (segStatus.downloadedBytes * 1000) / elapsed;
                        if (listener != null) listener.onSegmentState(id, "完成");
                        if (listener != null) listener.onSegmentDetail(id, segStatus.downloadedBytes,
                                segStatus.totalBytes, segStatus.lastSpeed, "完成");
                        return true;
                    }
                } catch (IOException e) {
                    if (cancelled) {
                        segStatus.status = "失败";
                        return false;
                    }
                    if (retry < MAX_RETRY) {
                        segStatus.status = "重试中";
                        segStatus.retryCount = retry + 1;
                        log(LogLevel.WARN, "⚠ 分段 " + id + " 下载失败(第" + (retry + 1) + "次重试): " + e.getMessage());
                        if (listener != null) listener.onSegmentState(id, "重试中");
                        if (listener != null) listener.onSegmentDetail(id, segStatus.downloadedBytes,
                                segStatus.totalBytes, segStatus.lastSpeed, "重试中");

                        // 自动代理切换：如果使用了代理且失败，标记并切换
                        if (aggressiveMode && !proxyPool.isEmpty()) {
                            markProxyFailed(lastFailedProxy);
                            log(LogLevel.INFO, "🔄 分段 " + id + " 自动切换到下一个代理...");
                        }

                        aggressiveRetryDelay(retry);
                    } else {
                        segStatus.status = "失败";
                        log(LogLevel.ERROR, "❌ 分段 " + id + " 下载失败已达最大重试次数: " + e.getMessage());
                        if (listener != null) listener.onSegmentState(id, "失败");
                        if (listener != null) listener.onSegmentDetail(id, segStatus.downloadedBytes,
                                segStatus.totalBytes, segStatus.lastSpeed, "失败");
                        return false;
                    }
                }
            }
            segStatus.status = "失败";
            return false;
        }

        private boolean doDownload(int retryCount, SegmentStatus segStatus) throws IOException {
            long currentStart = startPos + alreadyDownloaded;
            if (currentStart > endPos) return true;

            HttpURLConnection conn = null;
            InputStream in = null;
            RandomAccessFile raf = null;

            try {
                conn = openConnection(urlStr, true);
                conn.setRequestProperty("Range", "bytes=" + currentStart + "-" + endPos);
                conn.connect();

                int responseCode = conn.getResponseCode();

                if (responseCode == HttpURLConnection.HTTP_OK) {
                    // 服务器不支持 Range 请求，返回了完整文件
                    // 只有第一个检测到的线程执行下载，其他线程跳过
                    if (rangeNotSupported.compareAndSet(false, true)) {
                        log(LogLevel.WARN, "⚠ 服务器不支持分段下载(返回200)，切换为单线程直写模式");
                        // 本线程负责下载完整文件，直接写入最终文件
                        in = conn.getInputStream();
                        byte[] buffer = new byte[BUFFER_SIZE];
                        int len;
                        long totalWritten = 0;
                        // 直接写入最终输出文件，跳过临时分段文件
                        File finalFile = new File(savePath);
                        File parentDir = finalFile.getParentFile();
                        if (parentDir != null && !parentDir.exists()) parentDir.mkdirs();
                        try (FileOutputStream fos = new FileOutputStream(finalFile)) {
                            while ((len = in.read(buffer)) != -1) {
                                checkPaused();
                                if (cancelled) return false;
                                fos.write(buffer, 0, len);
                                downloadedBytes.addAndGet(len);
                                totalWritten += len;
                                segStatus.downloadedBytes = totalWritten;
                                segStatus.lastUpdateTime = System.currentTimeMillis();
                                if (fileSize > 0 && totalWritten >= fileSize) break;
                            }
                        }
                        fileSize = totalWritten; // 更新实际文件大小
                        segStatus.status = "完成";
                        if (listener != null) listener.onSegmentState(id, "完成(单线程)");
                        return true;
                    } else {
                        // 已有其他线程在处理，本线程直接退出
                        log(LogLevel.INFO, "分段 " + id + " 服务器不支持Range，已有其他线程处理，本线程退出");
                        segStatus.status = "跳过";
                        if (listener != null) listener.onSegmentState(id, "跳过(单线程模式)");
                        return true;
                    }
                }

                if (responseCode != HttpURLConnection.HTTP_PARTIAL) {
                    // 特殊处理 403：尝试提权后回退
                    if (responseCode == HttpURLConnection.HTTP_FORBIDDEN) {
                        boolean escalated = try403Escalation(id);
                        if (escalated) {
                            log(LogLevel.WARN, "[403] 提权已执行，将在下次重试时生效");
                            segStatus.status = "403-提权中";
                            if (listener != null) listener.onSegmentState(id, "403(提权中)");
                        } else {
                            log(LogLevel.WARN, "[403] 提权已尝试过，回退至普通失败处理");
                            segStatus.status = "失败";
                            if (listener != null) listener.onSegmentState(id, "失败(403-提权失败)");
                        }
                    } else {
                        log("分段 " + id + " 服务器返回: " + responseCode + " " + conn.getResponseMessage());
                        segStatus.status = "失败";
                        if (listener != null) listener.onSegmentState(id, "失败(" + responseCode + ")");
                    }
                    return false;
                }

                raf = new RandomAccessFile(tempFile, "rw");
                raf.seek(alreadyDownloaded);

                in = conn.getInputStream();
                byte[] buffer = new byte[BUFFER_SIZE];
                int len;
                while ((len = in.read(buffer)) != -1) {
                    checkPaused();
                    if (cancelled) return false;
                    raf.write(buffer, 0, len);
                    downloadedBytes.addAndGet(len);
                    segStatus.downloadedBytes += len;
                    segStatus.lastUpdateTime = System.currentTimeMillis();
                }

                if (listener != null) listener.onSegmentState(id, "完成");
                return true;
            } finally {
                if (in != null) try { in.close(); } catch (IOException ignored) {}
                if (raf != null) try { raf.close(); } catch (IOException ignored) {}
                if (conn != null) conn.disconnect();
            }
        }
    }

    // ================== 网站爬取 ==================

    /** 文件类型枚举：按类别识别文件，提供中文名称和图标 */
    public enum FileType {
        IMAGE("📷", "图片",
            "jpg", "jpeg", "png", "gif", "bmp", "svg", "webp", "ico", "tiff", "tif",
            "psd", "raw", "heic", "heif", "jfif", "pjpeg", "pjp"),
        DOCUMENT("📄", "文档",
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv", "rtf",
            "odt", "ods", "odp", "md", "epub", "mobi", "wps", "pages", "numbers", "key"),
        ARCHIVE("📦", "压缩",
            "zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso", "cab", "arj",
            "lzh", "zst", "lz4", "tgz", "tbz2", "txz"),
        VIDEO("🎬", "视频",
            "mp4", "avi", "mkv", "mov", "wmv", "flv", "webm", "m4v", "mpg", "mpeg",
            "3gp", "3g2", "ts", "m2ts", "vob", "ogv", "rm", "rmvb", "asf", "divx"),
        AUDIO("🎵", "音频",
            "mp3", "wav", "flac", "aac", "ogg", "wma", "m4a", "ape", "opus",
            "mid", "midi", "aiff", "alac", "amr", "ac3", "dts", "ra"),
        CODE("💻", "代码",
            "java", "py", "js", "ts", "html", "htm", "css", "xml", "json", "yaml",
            "yml", "c", "cpp", "cc", "h", "hpp", "cs", "go", "rs", "php", "rb",
            "sh", "bat", "cmd", "ps1", "sql", "toml", "ini", "cfg", "conf", "properties"),
        EXECUTABLE("⚙", "程序",
            "exe", "msi", "dmg", "pkg", "apk", "deb", "rpm", "jar", "war",
            "app", "bin", "run", "com", "bat", "cmd"),
        FONT("🔤", "字体",
            "ttf", "otf", "woff", "woff2", "eot", "ttc"),
        DISK("💿", "镜像",
            "iso", "img", "dmg", "vhd", "vhdx", "vmdk", "qcow2", "bin", "cue", "nrg");

        public final String icon;
        public final String categoryName;
        private final Set<String> extensions;

        FileType(String icon, String categoryName, String... exts) {
            this.icon = icon;
            this.categoryName = categoryName;
            this.extensions = new HashSet<>(Arrays.asList(exts));
        }

        /** 根据扩展名查找文件类型（不区分大小写），未匹配返回 null */
        public static FileType fromExtension(String ext) {
            if (ext == null || ext.isEmpty()) return null;
            String lower = ext.toLowerCase();
            for (FileType ft : values()) {
                if (ft.extensions.contains(lower)) return ft;
            }
            return null;
        }

        /** 根据文件名识别类型，返回 "图标 类别" 格式，如 "📷 图片" */
        public static String identify(String fileName) {
            String ext = getExtensionStatic(fileName);
            FileType ft = fromExtension(ext);
            if (ft != null) {
                return ft.icon + " " + ft.categoryName;
            }
            return ext.isEmpty() ? "❓ 未知" : ("📎 其他 (" + ext.toUpperCase() + ")");
        }

        /** 根据文件名返回简短标签，如 "图片/JPG" */
        public static String identifyShort(String fileName) {
            String ext = getExtensionStatic(fileName).toUpperCase();
            FileType ft = fromExtension(ext);
            if (ft != null) {
                return ft.categoryName + "/" + ext;
            }
            return ext.isEmpty() ? "未知" : ext;
        }

        /** 根据文件名返回类别名，如 "图片"、"文档"（用于筛选） */
        public static String getCategoryName(String fileName) {
            String ext = getExtensionStatic(fileName);
            FileType ft = fromExtension(ext);
            return ft != null ? ft.categoryName : (ext.isEmpty() ? "未知" : "其他");
        }

        /** 获取所有可下载的扩展名集合 */
        public static Set<String> getAllExtensions() {
            Set<String> all = new HashSet<>();
            for (FileType ft : values()) {
                all.addAll(ft.extensions);
            }
            return all;
        }

        private static String getExtensionStatic(String fileName) {
            if (fileName == null) return "";
            int dot = fileName.lastIndexOf('.');
            return dot > 0 && dot < fileName.length() - 1 ? fileName.substring(dot + 1) : "";
        }
    }

    /** 可下载的文件扩展名（由 FileType 枚举动态生成） */
    private static final Set<String> DOWNLOADABLE_EXTENSIONS = FileType.getAllExtensions();

    /**
     * 爬取网页，提取所有可下载的资源链接
     * @param pageUrl 网页 URL
     * @param cookie 可选的 Cookie（可为 null）
     * @return 发现的资源 URL 列表
     */
    public static List<FoundResource> crawlWebsite(String pageUrl, String cookie) throws IOException {
        List<FoundResource> resources = new ArrayList<>();
        HttpURLConnection conn = null;
        BufferedReader reader = null;

        try {
            URL url = new URL(pageUrl);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(15000);
            conn.setRequestProperty("User-Agent", UA_POOL[new Random().nextInt(UA_POOL.length)]);
            conn.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
            conn.setRequestProperty("Accept-Language", "en-US,en;q=0.9");
            if (cookie != null && !cookie.trim().isEmpty()) {
                conn.setRequestProperty("Cookie", cookie.trim());
            }

            conn.connect();
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + code);
            }

            StringBuilder html = new StringBuilder();
            reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
            String line;
            while ((line = reader.readLine()) != null) {
                html.append(line).append("\n");
            }

            // 解析 HTML，提取 <a href="..."> 链接
            Set<String> foundUrls = new LinkedHashSet<>();
            String body = html.toString();

            // 正则匹配 href 属性
            java.util.regex.Pattern pattern = java.util.regex.Pattern.compile(
                "<a\\s[^>]*href\\s*=\\s*[\"']([^\"'>]+)[\"']",
                java.util.regex.Pattern.CASE_INSENSITIVE
            );
            java.util.regex.Matcher matcher = pattern.matcher(body);

            URL baseUrl = url;
            while (matcher.find()) {
                String href = matcher.group(1).trim();
                if (href.isEmpty() || href.startsWith("#") || href.startsWith("javascript:")) continue;

                // 解析相对 URL
                URL resolved = resolveUrl(baseUrl, href);
                if (resolved == null) continue;

                String resolvedStr = resolved.toString();
                if (foundUrls.contains(resolvedStr)) continue;

                // 提取文件名
                String fileName = extractFileNameStatic(resolvedStr);
                String ext = getExtension(fileName).toLowerCase();

                if (DOWNLOADABLE_EXTENSIONS.contains(ext) || ext.isEmpty()) {
                    foundUrls.add(resolvedStr);
                    // 使用文件类型识别系统，返回 "📷 图片" 等友好格式
                    String type = FileType.identify(fileName);
                    // 尝试获取文件大小
                    long size = -1;
                    try {
                        size = getRemoteFileSize(resolvedStr);
                    } catch (Exception ignored) {}
                    resources.add(new FoundResource(resolvedStr, fileName, type, size));
                }
            }

        } finally {
            if (reader != null) try { reader.close(); } catch (IOException ignored) {}
            if (conn != null) conn.disconnect();
        }

        return resources;
    }

    private static URL resolveUrl(URL base, String href) {
        try {
            if (href.startsWith("//")) {
                return new URL(base.getProtocol() + ":" + href);
            }
            return new URL(base, href);
        } catch (MalformedURLException e) {
            return null;
        }
    }

    private static long getRemoteFileSize(String urlStr) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(urlStr).openConnection();
            c.setRequestMethod("HEAD");
            c.setConnectTimeout(5000);
            c.setReadTimeout(5000);
            c.setRequestProperty("User-Agent", UA_POOL[0]);
            return c.getContentLengthLong();
        } catch (Exception e) {
            return -1;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String extractFileNameStatic(String url) {
        try {
            String clean = url.contains("?") ? url.substring(0, url.indexOf('?')) : url;
            String name = clean.substring(clean.lastIndexOf('/') + 1);
            if (name.isEmpty()) name = "unknown";
            return name;
        } catch (Exception e) {
            return "unknown";
        }
    }

    private static String getExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot > 0 && dot < fileName.length() - 1 ? fileName.substring(dot + 1) : "";
    }

    /** 爬取结果：一个可下载资源 */
    public static class FoundResource {
        public final String url;
        public final String fileName;
        public final String type;       // 完整类型描述，如 "📷 图片"
        public final String shortType;  // 简短类型，如 "图片/JPG"
        public final String category;   // 类别名，如 "图片"（用于筛选）
        public final long fileSize;

        public FoundResource(String url, String fileName, String type, long fileSize) {
            this.url = url;
            this.fileName = fileName;
            this.type = type;
            this.shortType = FileType.identifyShort(fileName);
            this.category = FileType.getCategoryName(fileName);
            this.fileSize = fileSize;
        }

        @Override
        public String toString() {
            return fileName + (fileSize > 0 ? " (" + formatFileSize(fileSize) + ")" : "");
        }
    }

    // ================== 浏览器 Cookie 导入 ==================

    /** 浏览器 Cookie 条目 */
    public static class BrowserCookie {
        public final String name;
        public final String value;
        public final String domain;
        public final String path;

        public BrowserCookie(String name, String value, String domain, String path) {
            this.name = name;
            this.value = value;
            this.domain = domain;
            this.path = path;
        }

        @Override
        public String toString() {
            return name + "=" + value + " (" + domain + path + ")";
        }
    }

    /**
     * 浏览器 Cookie 读取器
     * 支持 Chrome 和 Firefox 的 Cookie 数据库读取
     */
    public static class BrowserCookieReader {

        /**
         * 查找系统中可用的浏览器配置
         */
        public static List<String> findBrowserProfiles() {
            List<String> profiles = new ArrayList<>();
            String os = System.getProperty("os.name").toLowerCase();
            String userHome = System.getProperty("user.home");

            if (os.contains("win")) {
                // Chrome
                String localAppData = System.getenv("LOCALAPPDATA");
                if (localAppData != null) {
                    File chromeDir = new File(localAppData + "\\Google\\Chrome\\User Data");
                    if (chromeDir.exists()) {
                        for (File f : chromeDir.listFiles()) {
                            if (f.isDirectory() && new File(f, "Network\\Cookies").exists()) {
                                profiles.add("Chrome:" + f.getAbsolutePath() + "\\Network\\Cookies");
                            }
                        }
                    }
                    // Edge (Chromium)
                    File edgeDir = new File(localAppData + "\\Microsoft\\Edge\\User Data");
                    if (edgeDir.exists()) {
                        for (File f : edgeDir.listFiles()) {
                            if (f.isDirectory() && new File(f, "Network\\Cookies").exists()) {
                                profiles.add("Edge:" + f.getAbsolutePath() + "\\Network\\Cookies");
                            }
                        }
                    }
                }
                // Firefox
                String appData = System.getenv("APPDATA");
                if (appData != null) {
                    File ffDir = new File(appData + "\\Mozilla\\Firefox\\Profiles");
                    if (ffDir.exists()) {
                        for (File f : ffDir.listFiles()) {
                            if (f.isDirectory() && new File(f, "cookies.sqlite").exists()) {
                                profiles.add("Firefox:" + f.getAbsolutePath() + "\\cookies.sqlite");
                            }
                        }
                    }
                }
            } else if (os.contains("mac")) {
                File chromeDir = new File(userHome + "/Library/Application Support/Google/Chrome");
                if (chromeDir.exists()) {
                    for (File f : chromeDir.listFiles()) {
                        if (f.isDirectory() && new File(f, "Cookies").exists()) {
                            profiles.add("Chrome:" + f.getAbsolutePath() + "/Cookies");
                        }
                    }
                }
                File ffDir = new File(userHome + "/Library/Application Support/Firefox/Profiles");
                if (ffDir.exists()) {
                    for (File f : ffDir.listFiles()) {
                        if (f.isDirectory() && new File(f, "cookies.sqlite").exists()) {
                            profiles.add("Firefox:" + f.getAbsolutePath() + "/cookies.sqlite");
                        }
                    }
                }
            } else {
                // Linux
                File chromeDir = new File(userHome + "/.config/google-chrome");
                if (chromeDir.exists()) {
                    for (File f : chromeDir.listFiles()) {
                        if (f.isDirectory() && new File(f, "Cookies").exists()) {
                            profiles.add("Chrome:" + f.getAbsolutePath() + "/Cookies");
                        }
                    }
                }
                File ffDir = new File(userHome + "/.mozilla/firefox");
                if (ffDir.exists()) {
                    for (File f : ffDir.listFiles()) {
                        if (f.isDirectory() && new File(f, "cookies.sqlite").exists()) {
                            profiles.add("Firefox:" + f.getAbsolutePath() + "/cookies.sqlite");
                        }
                    }
                }
            }
            return profiles;
        }

        /**
         * 从 Chrome/Chromium Cookie 数据库导入（仅限 Windows，使用 PowerShell 解密）
         * @param cookieDbPath Cookie 数据库文件路径 (Network/Cookies 文件的完整路径)
         * @param domainFilter 域名过滤（如 ".example.com"），null 表示不过滤
         */
        public static List<BrowserCookie> importChromeCookies(String cookieDbPath, String domainFilter) throws IOException {
            List<BrowserCookie> cookies = new ArrayList<>();
            String os = System.getProperty("os.name").toLowerCase();

            if (os.contains("win")) {
                File srcFile = new File(cookieDbPath);
                if (!srcFile.exists()) {
                    throw new IOException("Cookie 数据库不存在: " + cookieDbPath);
                }

                // 找到 Chrome 的 Local State 文件（在 User Data 目录下）
                // cookieDbPath 格式: .../User Data/Default/Network/Cookies (或 Profile X/Network/Cookies)
                File cookiesFile = new File(cookieDbPath);
                File networkDir = cookiesFile.getParentFile();  // Network/
                File profileDir = networkDir != null ? networkDir.getParentFile() : null;  // Default/
                File userDataDir = profileDir != null ? profileDir.getParentFile() : null;  // User Data/
                File localStateFile = userDataDir != null ? new File(userDataDir, "Local State") : null;

                // 复制 Cookies 和 Local State 到临时目录
                File tempCopy = new File(getTempDir(), "chrome_cookies_temp_" + System.currentTimeMillis());
                Files.copy(srcFile.toPath(), tempCopy.toPath(), StandardCopyOption.REPLACE_EXISTING);

                File tempLocalState = null;
                if (localStateFile != null && localStateFile.exists()) {
                    tempLocalState = new File(getTempDir(), "chrome_local_state_temp_" + System.currentTimeMillis());
                    Files.copy(localStateFile.toPath(), tempLocalState.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }

                try {
                    // 使用 PowerShell 完整解密：DPAPI 解密密钥 + AES-GCM 解密值
                    String domainClause = domainFilter != null ?
                            "WHERE host_key LIKE '%" + domainFilter.replace("'", "''") + "%'" : "";

                    String psScript =
                        "$ErrorActionPreference = 'Stop';" +
                        "try {" +
                        // 1. 读取 encrypted_key from Local State
                        "  $localStatePath = '" + (tempLocalState != null ? tempLocalState.getAbsolutePath().replace("\\", "\\\\") : "") + "';" +
                        "  $key = $null;" +
                        "  if ($localStatePath -ne '' -and (Test-Path $localStatePath)) {" +
                        "    $json = Get-Content $localStatePath -Raw -Encoding UTF8 | ConvertFrom-Json;" +
                        "    $encKeyB64 = $json.os_crypt.encrypted_key;" +
                        "    if ($encKeyB64) {" +
                        // 2. DPAPI 解密密钥（去掉 'DPAPI' 前缀）
                        "      $encKey = [Convert]::FromBase64String($encKeyB64);" +
                        "      if ($encKey[0] -eq 0x44 -and $encKey[1] -eq 0x50) { $encKey = $encKey[5..($encKey.Length-1)]; }" +
                        "      $key = [System.Security.Cryptography.ProtectedData]::Unprotect($encKey, $null, 'CurrentUser');" +
                        "    }" +
                        "  }" +
                        // 3. 如果没找到 key，尝试直接 DPAPI 解密（旧版 Chrome）
                        "  if ($key -eq $null) { Write-Output 'KEY_NOT_FOUND'; }" +
                        "  else { Write-Output ('KEY_OK:' + [Convert]::ToBase64String($key)); }" +
                        "} catch { Write-Output ('KEY_ERROR:' + $_.Exception.Message); }";

                    // 先获取解密密钥
                    ProcessBuilder pbKey = new ProcessBuilder("powershell.exe", "-NoProfile", "-Command", psScript);
                    pbKey.redirectErrorStream(true);
                    Process procKey = pbKey.start();
                    String keyResult;
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(procKey.getInputStream()))) {
                        keyResult = br.readLine();
                    }
                    procKey.waitFor(15, TimeUnit.SECONDS);

                    byte[] aesKey = null;
                    if (keyResult != null && keyResult.startsWith("KEY_OK:")) {
                        aesKey = Base64.getDecoder().decode(keyResult.substring(7));
                    }

                    // 4. 读取 Cookie 数据（使用 ADODB 读取 SQLite）
                    String readScript =
                        "$ErrorActionPreference = 'Stop';" +
                        "$path = '" + tempCopy.getAbsolutePath().replace("\\", "\\\\") + "';" +
                        "try {" +
                        "  $conn = New-Object -ComObject ADODB.Connection;" +
                        "  $conn.Open('DRIVER=SQLite3 ODBC Driver;Database=' + $path);" +
                        "  $sql = 'SELECT host_key, name, encrypted_value, path FROM cookies " + domainClause + " LIMIT 500';" +
                        "  $rs = $conn.Execute($sql);" +
                        "  while (!$rs.EOF) {" +
                        "    $host = $rs.Fields('host_key').Value;" +
                        "    $name = $rs.Fields('name').Value;" +
                        "    $encVal = $rs.Fields('encrypted_value').Value;" +
                        "    $path = $rs.Fields('path').Value;" +
                        "    if ($encVal -ne $null -and $encVal.Length -gt 0) {" +
                        "      Write-Output ($host + '|' + $name + '|' + [Convert]::ToBase64String($encVal) + '|' + $path);" +
                        "    }" +
                        "    $rs.MoveNext();" +
                        "  }" +
                        "  $rs.Close(); $conn.Close();" +
                        "} catch { Write-Output ('READ_ERROR:' + $_.Exception.Message); }";

                    ProcessBuilder pbRead = new ProcessBuilder("powershell.exe", "-NoProfile", "-Command", readScript);
                    pbRead.redirectErrorStream(true);
                    Process procRead = pbRead.start();

                    try (BufferedReader br = new BufferedReader(new InputStreamReader(procRead.getInputStream()))) {
                        String line;
                        while ((line = br.readLine()) != null) {
                            line = line.trim();
                            if (line.isEmpty() || line.startsWith("READ_ERROR:") || line.startsWith("KEY_")) continue;
                            String[] parts = line.split("\\|", 4);
                            if (parts.length >= 2) {
                                String host = parts[0];
                                String name = parts[1];
                                String value = "";
                                if (parts.length >= 3 && !parts[2].isEmpty()) {
                                    try {
                                        value = decryptChromeValue(parts[2], aesKey);
                                    } catch (Exception e) {
                                        value = "[解密失败]";
                                    }
                                }
                                String path = parts.length >= 4 ? parts[3] : "/";
                                // 跳过空值和解密失败的值
                                if (!value.isEmpty() && !value.startsWith("[")) {
                                    cookies.add(new BrowserCookie(name, value, host, path));
                                }
                            }
                        }
                    }
                    procRead.waitFor(30, TimeUnit.SECONDS);

                } catch (Exception e) {
                    throw new IOException("读取 Chrome Cookie 失败: " + e.getMessage(), e);
                } finally {
                    tempCopy.delete();
                    if (tempLocalState != null) tempLocalState.delete();
                }
            } else {
                // macOS/Linux: 使用 Firefox 兼容方式读取
                cookies = readFirefoxCookiesNatively(cookieDbPath, domainFilter);
            }
            return cookies;
        }

        /**
         * 从 Firefox Cookie 数据库导入
         */
        public static List<BrowserCookie> importFirefoxCookies(String cookieDbPath, String domainFilter) throws IOException {
            return readFirefoxCookiesNatively(cookieDbPath, domainFilter);
        }

        /**
         * 原生 SQLite 读取（适用于 Firefox 未加密的 cookies.sqlite）
         */
        private static List<BrowserCookie> readFirefoxCookiesNatively(String dbPath, String domainFilter) throws IOException {
            List<BrowserCookie> cookies = new ArrayList<>();
            File dbFile = new File(dbPath);
            if (!dbFile.exists()) {
                throw new IOException("Cookie 数据库不存在: " + dbPath);
            }

            // 复制到临时目录
            File tempCopy = new File(getTempDir(), "ff_cookies_temp_" + System.currentTimeMillis());
            Files.copy(dbFile.toPath(), tempCopy.toPath(), StandardCopyOption.REPLACE_EXISTING);

            try (RandomAccessFile raf = new RandomAccessFile(tempCopy, "r")) {
                // 简单 SQLite 解析：扫描文件中的文本模式
                // SQLite 以 UTF-8 存储文本，我们可以扫描可读文本段
                byte[] buffer = new byte[(int) raf.length()];
                raf.readFully(buffer);
                String content = new String(buffer, StandardCharsets.UTF_8);

                // 尝试查找常见的 Cookie 模式: name=value	Domain
                java.util.regex.Pattern cookiePattern = java.util.regex.Pattern.compile(
                    "([a-zA-Z0-9_.%-]+?)=([^\\t\\n]{1,200}?)\\t\\.?([a-zA-Z0-9.-]+)\\t(/[^\\t]*)?"
                );
                java.util.regex.Matcher matcher = cookiePattern.matcher(content);
                while (matcher.find()) {
                    String name = matcher.group(1);
                    String value = matcher.group(2);
                    String domain = matcher.group(3);
                    String path = matcher.group(4) != null ? matcher.group(4) : "/";

                    if (domainFilter != null && !domain.contains(domainFilter.replace(".", ""))) {
                        continue;
                    }
                    // 排除明显不是 Cookie 的内容
                    if (name.length() > 50 || value.length() > 500) continue;
                    if (name.contains(" ") || name.contains("\"")) continue;

                    cookies.add(new BrowserCookie(name, value, domain, path));
                }
            } finally {
                tempCopy.delete();
            }

            return cookies;
        }

        /** 
         * 解密 Chrome Cookie 值
         * Chrome v10+: AES-256-GCM (密钥由 DPAPI 保护) 
         * Chrome 旧版: 直接 DPAPI 解密
         */
        private static String decryptChromeValue(String b64Encrypted, byte[] aesKey) throws Exception {
            byte[] encrypted = Base64.getDecoder().decode(b64Encrypted);
            if (encrypted.length == 0) return "";

            // Chrome v10+ 格式: "v10" (3 bytes) + 12 bytes nonce + ciphertext + 16 bytes GCM tag
            if (encrypted.length >= 3 && encrypted[0] == 'v' && encrypted[1] == '1' && encrypted[2] == '0') {
                if (aesKey == null) {
                    // 没有 AES 密钥，尝试用 PowerShell 直接解密
                    return decryptViaPowerShell(b64Encrypted);
                }
                // 提取 nonce (12 bytes after "v10") 和 ciphertext + tag
                int nonceLen = 12;
                int tagLen = 16;
                if (encrypted.length < 3 + nonceLen + tagLen + 1) {
                    // 数据太短，可能是未加密的
                    return new String(encrypted, StandardCharsets.UTF_8).trim();
                }
                byte[] nonce = new byte[nonceLen];
                System.arraycopy(encrypted, 3, nonce, 0, nonceLen);
                int ciphertextLen = encrypted.length - 3 - nonceLen - tagLen;
                byte[] ciphertext = new byte[ciphertextLen];
                byte[] tag = new byte[tagLen];
                System.arraycopy(encrypted, 3 + nonceLen, ciphertext, 0, ciphertextLen);
                System.arraycopy(encrypted, 3 + nonceLen + ciphertextLen, tag, 0, tagLen);

                try {
                    // 使用 Java 内置的 AES-GCM 解密
                    javax.crypto.Cipher cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
                    javax.crypto.spec.GCMParameterSpec gcmSpec = new javax.crypto.spec.GCMParameterSpec(128, nonce);
                    javax.crypto.spec.SecretKeySpec keySpec = new javax.crypto.spec.SecretKeySpec(aesKey, "AES");
                    cipher.init(javax.crypto.Cipher.DECRYPT_MODE, keySpec, gcmSpec);
                    // 需要将 ciphertext 和 tag 合并
                    byte[] combined = new byte[ciphertextLen + tagLen];
                    System.arraycopy(ciphertext, 0, combined, 0, ciphertextLen);
                    System.arraycopy(tag, 0, combined, ciphertextLen, tagLen);
                    byte[] decrypted = cipher.doFinal(combined);
                    return new String(decrypted, StandardCharsets.UTF_8).trim();
                } catch (Exception e) {
                    // Java 内置解密失败，回退到 PowerShell
                    return decryptViaPowerShell(b64Encrypted);
                }
            }

            // 旧版 Chrome: 直接 DPAPI 解密（无 v10 前缀）
            // 尝试用 PowerShell DPAPI
            return decryptViaPowerShell(b64Encrypted);
        }

        /** 通过 PowerShell DPAPI 直接解密（回退方案） */
        private static String decryptViaPowerShell(String b64Encrypted) throws Exception {
            String hexStr = bytesToHex(Base64.getDecoder().decode(b64Encrypted));
            // 转换为 PowerShell 字节数组格式
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < hexStr.length(); i += 2) {
                if (sb.length() > 0) sb.append(',');
                sb.append(hexStr.substring(i, Math.min(i + 2, hexStr.length())));
            }
            String psScript =
                "$ErrorActionPreference = 'Stop';" +
                "Add-Type -AssemblyName System.Security;" +
                "$hex = '" + sb.toString() + "';" +
                "$bytes = [byte[]]($hex -split ',' | ForEach-Object { [Convert]::ToByte($_, 16) });" +
                "try {" +
                "  $dec = [System.Security.Cryptography.ProtectedData]::Unprotect($bytes, $null, 'CurrentUser');" +
                "  Write-Output ([System.Text.Encoding]::UTF8.GetString($dec));" +
                "} catch { Write-Output ''; }";

            ProcessBuilder pb = new ProcessBuilder("powershell.exe", "-NoProfile", "-Command", psScript);
            pb.redirectErrorStream(true);
            Process proc = pb.start();
            String result;
            try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream()))) {
                result = br.readLine();
            }
            proc.waitFor(10, TimeUnit.SECONDS);
            return result != null ? result.trim() : "";
        }

        private static String bytesToHex(byte[] bytes) {
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) {
                sb.append(String.format("%02X", b));
            }
            return sb.toString();
        }
    }

    // ================== 下载队列 ==================

    /** 下载队列条目 */
    public static class QueueItem {
        public final String url;
        public final String savePath;
        public final int threadCount;
        public volatile String status; // "等待"/"下载中"/"完成"/"失败"/"跳过"
        public volatile long fileSize;
        public volatile String fileName;

        public QueueItem(String url, String savePath, int threadCount) {
            this.url = url;
            this.savePath = savePath;
            this.threadCount = threadCount;
            this.status = "等待";
            this.fileName = extractFileName(url);
        }

        public QueueItem(String url, String savePath) {
            this(url, savePath, DEFAULT_THREAD_COUNT);
        }

        private static String extractFileName(String url) {
            try {
                String clean = url.contains("?") ? url.substring(0, url.indexOf('?')) : url;
                String name = clean.substring(clean.lastIndexOf('/') + 1);
                if (name.isEmpty() || !name.contains(".")) name = "download_" + System.currentTimeMillis();
                return name;
            } catch (Exception e) {
                return "download_" + System.currentTimeMillis();
            }
        }
    }

    /**
     * 下载队列管理器 - 批量下载
     */
    public static class DownloadQueue {
        private final List<QueueItem> items = Collections.synchronizedList(new ArrayList<>());
        private volatile int currentIndex = -1;
        private volatile boolean running = false;
        private volatile boolean cancelled = false;
        private final int threadCount;
        private final String userAgent;
        private final Map<String, String> customHeaders;
        private final String cookie;
        private final Proxy proxy;
        private final String proxyUser;
        private final String proxyPassword;
        private final boolean aggressiveMode;
        private final List<ProxyInfo> proxyPool;
        private DownloadListener listener;

        public DownloadQueue(int threadCount, String userAgent,
                            Map<String, String> customHeaders, String cookie,
                            Proxy proxy, String proxyUser, String proxyPassword,
                            boolean aggressiveMode, List<ProxyInfo> proxyPool) {
            this.threadCount = threadCount;
            this.userAgent = userAgent;
            this.customHeaders = customHeaders != null ? new LinkedHashMap<>(customHeaders) : new LinkedHashMap<>();
            this.cookie = cookie;
            this.proxy = proxy;
            this.proxyUser = proxyUser;
            this.proxyPassword = proxyPassword;
            this.aggressiveMode = aggressiveMode;
            this.proxyPool = proxyPool != null ? new ArrayList<>(proxyPool) : new ArrayList<>();
        }

        public void setListener(DownloadListener listener) { this.listener = listener; }

        public void addItem(QueueItem item) { items.add(item); }
        public void addItem(String url, String savePath) { items.add(new QueueItem(url, savePath, threadCount)); }
        public List<QueueItem> getItems() { return new ArrayList<>(items); }
        public int getCurrentIndex() { return currentIndex; }
        public int getTotalCount() { return items.size(); }
        public int getCompletedCount() {
            int count = 0;
            for (QueueItem item : items) {
                if ("完成".equals(item.status)) count++;
            }
            return count;
        }
        public int getFailedCount() {
            int count = 0;
            for (QueueItem item : items) {
                if ("失败".equals(item.status)) count++;
            }
            return count;
        }
        public boolean isRunning() { return running; }
        public void cancel() { this.cancelled = true; }
        public void removeItem(int index) { if (index >= 0 && index < items.size()) items.remove(index); }
        public void clearCompleted() {
            items.removeIf(item -> "完成".equals(item.status) || "跳过".equals(item.status));
        }

        /** 开始批量下载 */
        public void start() {
            running = true;
            cancelled = false;
            for (currentIndex = 0; currentIndex < items.size(); currentIndex++) {
                if (cancelled) break;
                QueueItem item = items.get(currentIndex);
                if ("完成".equals(item.status) || "跳过".equals(item.status)) continue;

                item.status = "下载中";
                if (listener != null) {
                    listener.onQueueNext(currentIndex, items.size(), item.url, item.fileName);
                    listener.onLog(LogLevel.INFO, "📦 队列 [" + (currentIndex + 1) + "/" + items.size() + "] " + item.fileName);
                }

                MultiThreadDownloader downloader = new MultiThreadDownloader(item.url, item.savePath, item.threadCount);
                downloader.setUserAgent(userAgent);
                downloader.setCustomHeaders(customHeaders);
                if (cookie != null && !cookie.isEmpty()) downloader.setCookie(cookie);
                downloader.setAggressiveMode(aggressiveMode);
                if (proxy != null) {
                    downloader.setProxy(((InetSocketAddress)proxy.address()).getHostString(),
                            ((InetSocketAddress)proxy.address()).getPort(), proxyUser, proxyPassword);
                }
                for (ProxyInfo pi : proxyPool) {
                    downloader.addProxyToPool(pi.host, pi.port, pi.type, pi.username, pi.password);
                }
                downloader.setListener(new DownloadListener() {
                    @Override
                    public void onLog(String msg) {
                        if (listener != null) listener.onLog(msg);
                    }
                    @Override
                    public void onLog(LogLevel level, String msg) {
                        if (listener != null) listener.onLog(level, msg);
                    }
                });

                try {
                    downloader.start();
                    item.status = "完成";
                    if (listener != null) listener.onLog(LogLevel.INFO, "✅ 队列任务完成: " + item.fileName);
                } catch (IOException e) {
                    item.status = "失败";
                    if (listener != null) listener.onLog(LogLevel.ERROR, "❌ 队列任务失败: " + item.fileName + " - " + e.getMessage());
                }
            }
            running = false;
            if (listener != null && !cancelled) {
                int completed = getCompletedCount();
                int failed = getFailedCount();
                listener.onLog(LogLevel.INFO, "🏁 下载队列完成: " + completed + " 成功, " + failed + " 失败");
            }
        }
    }

    // ================== CLI 入口（命令行静默模式） ==================

    public static void main(String[] args) {
        ensureDirectories();

        if (args.length < 1) {
            printUsage();
            return;
        }

        // 解析参数
        String url = null;
        String savePath = null;
        int threadCount = DEFAULT_THREAD_COUNT;
        String userAgent = null;
        String cookie = null;
        String proxyHost = null;
        int proxyPort = 0;
        String proxyUser = null;
        String proxyPass = null;
        String proxyType = "HTTP";
        boolean aggressive = false;
        String proxyListFile = null;
        long maxSegmentSize = 0;
        boolean quiet = false;
        String crawlUrl = null;
        String outputDir = null;

        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "-o": case "--output": savePath = args[++i]; break;
                case "-t": case "--threads":
                    threadCount = parsePositiveInt(args[++i], DEFAULT_THREAD_COUNT);
                    if (threadCount > 32) threadCount = 32;
                    break;
                case "-ua": case "--user-agent": userAgent = args[++i]; break;
                case "-c": case "--cookie": cookie = args[++i]; break;
                case "-p": case "--proxy":
                    proxyHost = args[++i];
                    proxyPort = Integer.parseInt(args[++i]);
                    if (i + 1 < args.length && !args[i + 1].startsWith("-")) {
                        proxyUser = args[++i];
                        if (i + 1 < args.length && !args[i + 1].startsWith("-")) {
                            proxyPass = args[++i];
                        }
                    }
                    break;
                case "--proxy-type": proxyType = args[++i]; break;
                case "--aggressive": aggressive = true; break;
                case "--proxy-pool": proxyListFile = args[++i]; break;
                case "--max-segment": maxSegmentSize = parseSizeLimit(args[++i]); break;
                case "-q": case "--quiet": quiet = true; break;
                case "--crawl": crawlUrl = args[++i]; break;
                case "-d": case "--dir": outputDir = args[++i]; break;
                case "-h": case "--help": printUsage(); return;
                default:
                    if (!args[i].startsWith("-") && url == null) { url = args[i]; }
            }
        }

        // 爬取模式
        if (crawlUrl != null) {
            try {
                System.out.println("正在爬取: " + crawlUrl);
                List<FoundResource> resources = crawlWebsite(crawlUrl, cookie);
                System.out.println("找到 " + resources.size() + " 个资源:");
                for (FoundResource r : resources) {
                    System.out.printf("  %-40s %6s  %s%n", r.fileName,
                            r.fileSize > 0 ? formatFileSize(r.fileSize) : "未知", r.url);
                }
            } catch (IOException e) {
                System.err.println("爬取失败: " + e.getMessage());
                System.exit(1);
            }
            return;
        }

        if (url == null) {
            System.err.println("错误: 请提供下载 URL");
            printUsage();
            System.exit(1);
        }

        if (savePath == null) {
            savePath = outputDir != null ?
                new File(outputDir, extractFileName(url)).getAbsolutePath() : extractFileName(url);
        }

        try {
            MultiThreadDownloader downloader = new MultiThreadDownloader(url, savePath, threadCount);

            if (userAgent != null) downloader.setUserAgent(userAgent);
            if (cookie != null) downloader.setCookie(cookie);
            downloader.setAggressiveMode(aggressive);

            if (proxyHost != null && proxyPort > 0) {
                downloader.setProxy(proxyHost, proxyPort, proxyUser, proxyPass);
                downloader.setProxyType("SOCKS".equalsIgnoreCase(proxyType) ? Proxy.Type.SOCKS : Proxy.Type.HTTP);
            }

            if (proxyListFile != null) {
                String content = new String(Files.readAllBytes(Paths.get(proxyListFile)));
                downloader.setProxyPoolFromText(content);
            }

            if (maxSegmentSize > 0) downloader.setMaxSegmentSize(maxSegmentSize);

            final boolean isQuiet = quiet;
            downloader.setListener(new DownloadListener() {
                @Override
                public void onProgress(long downloaded, long fileSize, long speed, String eta) {
                    if (isQuiet) return;
                    int percent = (int) Math.min((downloaded * 100) / Math.max(fileSize, 1), 100);
                    StringBuilder bar = new StringBuilder("[");
                    int filled = percent / 5;
                    for (int i = 0; i < 20; i++) {
                        if (i < filled) bar.append("█");
                        else if (i == filled) bar.append("⛁");
                        else bar.append(" ");
                    }
                    bar.append("]");
                    System.out.printf("\r%s %3d%% | %s/%s | %s/s | 剩余 %s   ",
                            bar.toString(), percent,
                            formatFileSize(downloaded), formatFileSize(fileSize),
                            formatFileSize(speed), eta);
                }
                @Override
                public void onComplete(long totalTimeMs) {
                    if (!isQuiet) System.out.println();
                    System.out.println("✅ 下载完成！耗时: " + formatTimeStatic(totalTimeMs));
                }
                @Override
                public void onError(String error) {
                    System.err.println("❌ " + error);
                }
                @Override
                public void onLog(LogLevel level, String message) {
                    if (!isQuiet) {
                        if (level == LogLevel.ERROR) System.err.println(level.icon + " " + message);
                        else System.out.println(level.icon + " " + message);
                    }
                }
            });
            downloader.start();
        } catch (IOException e) {
            System.err.println("下载失败: " + e.getMessage());
            System.exit(1);
        }
    }

    private static long parseSizeLimit(String str) {
        if (str == null || str.isEmpty()) return 0;
        try {
            str = str.trim().toUpperCase();
            long multiplier = 1;
            if (str.endsWith("GB")) { multiplier = 1024L * 1024 * 1024; str = str.replace("GB", "").trim(); }
            else if (str.endsWith("MB")) { multiplier = 1024 * 1024; str = str.replace("MB", "").trim(); }
            else if (str.endsWith("KB")) { multiplier = 1024; str = str.replace("KB", "").trim(); }
            else if (str.endsWith("B")) { str = str.replace("B", "").trim(); }
            return (long)(Double.parseDouble(str) * multiplier);
        } catch (NumberFormatException e) { return 0; }
    }

    private static String extractFileName(String url) {
        try {
            String cleanUrl = url.contains("?") ? url.substring(0, url.indexOf('?')) : url;
            String fileName = cleanUrl.substring(cleanUrl.lastIndexOf('/') + 1);
            if (fileName.isEmpty() || !fileName.contains(".")) {
                fileName = "download_" + System.currentTimeMillis();
            }
            return fileName;
        } catch (Exception e) {
            return "download_" + System.currentTimeMillis();
        }
    }

    private static int parsePositiveInt(String str, int defaultValue) {
        try {
            int val = Integer.parseInt(str.trim());
            return val > 0 ? val : defaultValue;
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    private static void printUsage() {
        System.out.println("==========================================");
        System.out.println("      多线程下载工具 - 使用说明");
        System.out.println("==========================================");
        System.out.println("用法:");
        System.out.println("  java MultiThreadDownloader <URL> [选项]");
        System.out.println("  java DownloaderGUI                      (图形界面)");
        System.out.println();
        System.out.println("选项:");
        System.out.println("  -o, --output <路径>      文件保存路径");
        System.out.println("  -t, --threads <数量>     并发线程数 (1-32, 默认4)");
        System.out.println("  -ua, --user-agent <UA>   自定义 User-Agent");
        System.out.println("  -c, --cookie <Cookie>    设置 Cookie");
        System.out.println("  -p, --proxy <主机> <端口> [用户] [密码]   HTTP/SOCKS 代理");
        System.out.println("  --proxy-type <类型>      代理类型 HTTP 或 SOCKS");
        System.out.println("  --proxy-pool <文件>      代理池列表文件 (每行 host:port)");
        System.out.println("  --aggressive             启用激进模式 (UA轮换+IP池+回退)");
        System.out.println("  --max-segment <大小>     单连接大小限制 (如 5MB)");
        System.out.println("  --crawl <URL>            爬取网页并列出可下载资源");
        System.out.println("  -d, --dir <目录>         输出目录");
        System.out.println("  -q, --quiet              静默模式 (仅输出结果)");
        System.out.println("  -h, --help               显示帮助");
        System.out.println();
        System.out.println("示例:");
        System.out.println("  java MultiThreadDownloader https://example.com/file.zip");
        System.out.println("  java MultiThreadDownloader https://example.com/video.mp4 -o D:/video.mp4 -t 8");
        System.out.println("  java MultiThreadDownloader URL -p 127.0.0.1 7890 -c 'token=abc123' --aggressive");
        System.out.println("  java MultiThreadDownloader --crawl https://example.com/files/ -c 'session=xyz'");
        System.out.println("  java MultiThreadDownloader URL -t 16 --max-segment 5MB --proxy-pool proxies.txt -q");
        System.out.println();
        System.out.println("特性:");
        System.out.println("  ● 多线程并发下载，提速明显");
        System.out.println("  ● 支持断点续传，中断后自动恢复");
        System.out.println("  ● 激进模式：UA轮换 + 浏览器指纹伪装 + IP池轮换");
        System.out.println("  ● 四级回退：激进→正常→单线程→无代理直连");
        System.out.println("  ● 网站爬取：自动提取页面中可下载的资源链接");
        System.out.println("  ● 代理可用性检测 + 自动切换");
        System.out.println("  ● 日志分级 (INFO/WARN/ERROR) + 诊断包导出");
        System.out.println("  ● 支持 HTTP/SOCKS 代理 + Cookie");
        System.out.println("  ● 支持图形界面 (运行 DownloaderGUI)");
        System.out.println("  ● 配置目录: config/  临时文件: temp/");
        System.out.println("==========================================");
    }
}
