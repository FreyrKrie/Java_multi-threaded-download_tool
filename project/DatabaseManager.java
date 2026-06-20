import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 持久化数据管理器
 * 使用文件系统实现轻量级数据存储，无需外部数据库依赖。
 * 
 * 存储结构：
 *   config/download_history.txt   - 下载历史记录（管道分隔）
 *   config/settings.properties    - 用户配置（key=value）
 *   config/proxy_pool.txt         - 代理池状态
 *   config/resume_state.txt       - 断点恢复状态
 *   config/queue_state.txt        - 下载队列状态
 */
public class DatabaseManager {

    private static final File CONFIG_DIR;
    private static final File HISTORY_FILE;
    private static final File SETTINGS_FILE;
    private static final File PROXY_POOL_FILE;
    private static final File RESUME_FILE;
    private static final File QUEUE_STATE_FILE;

    static {
        CONFIG_DIR = new File(System.getProperty("user.dir"), "config");
        if (!CONFIG_DIR.exists()) CONFIG_DIR.mkdirs();
        HISTORY_FILE = new File(CONFIG_DIR, "download_history.txt");
        SETTINGS_FILE = new File(CONFIG_DIR, "settings.properties");
        PROXY_POOL_FILE = new File(CONFIG_DIR, "proxy_pool.txt");
        RESUME_FILE = new File(CONFIG_DIR, "resume_state.txt");
        QUEUE_STATE_FILE = new File(CONFIG_DIR, "queue_state.txt");
    }

    // ==================== 下载记录 ====================

    /** 一条下载历史记录 */
    public static class DownloadRecord {
        public final long id;
        public final String url;
        public final String fileName;
        public final String savePath;
        public final long fileSize;
        public final String status;          // "完成" / "失败" / "取消"
        public final int threadCount;
        public final boolean aggressiveMode;
        public final String timestamp;       // ISO 格式
        public final long durationMs;
        public final String errorMessage;

        public DownloadRecord(long id, String url, String fileName, String savePath,
                             long fileSize, String status, int threadCount,
                             boolean aggressiveMode, String timestamp,
                             long durationMs, String errorMessage) {
            this.id = id;
            this.url = url;
            this.fileName = fileName;
            this.savePath = savePath;
            this.fileSize = fileSize;
            this.status = status;
            this.threadCount = threadCount;
            this.aggressiveMode = aggressiveMode;
            this.timestamp = timestamp;
            this.durationMs = durationMs;
            this.errorMessage = errorMessage;
        }

        @Override
        public String toString() {
            return String.format("[%s] %s - %s (%s)",
                    timestamp, fileName, status,
                    fileSize > 0 ? MultiThreadDownloader.formatFileSize(fileSize) : "未知");
        }
    }

    /**
     * 保存一条下载记录
     */
    public static synchronized void saveDownloadRecord(DownloadRecord record) {
        try {
            // 读取现有记录以确定 ID
            long nextId = record.id > 0 ? record.id : getNextHistoryId();
            String line = String.join("\t",
                    String.valueOf(nextId),
                    escapeField(record.url),
                    escapeField(record.fileName),
                    escapeField(record.savePath),
                    String.valueOf(record.fileSize),
                    record.status,
                    String.valueOf(record.threadCount),
                    String.valueOf(record.aggressiveMode),
                    record.timestamp,
                    String.valueOf(record.durationMs),
                    escapeField(record.errorMessage != null ? record.errorMessage : "")
            );
            try (FileWriter fw = new FileWriter(HISTORY_FILE, StandardCharsets.UTF_8, true);
                 BufferedWriter bw = new BufferedWriter(fw)) {
                bw.write(line);
                bw.newLine();
            }
        } catch (IOException e) {
            System.err.println("保存下载记录失败: " + e.getMessage());
        }
    }

    /**
     * 加载全部下载历史
     */
    public static synchronized List<DownloadRecord> loadDownloadHistory() {
        List<DownloadRecord> records = new ArrayList<>();
        if (!HISTORY_FILE.exists()) return records;

        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(HISTORY_FILE), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.trim().isEmpty()) continue;
                String[] parts = line.split("\t", 11);
                if (parts.length >= 10) {
                    try {
                        records.add(new DownloadRecord(
                                Long.parseLong(parts[0]),
                                unescapeField(parts[1]),
                                unescapeField(parts[2]),
                                unescapeField(parts[3]),
                                Long.parseLong(parts[4]),
                                parts[5],
                                Integer.parseInt(parts[6]),
                                Boolean.parseBoolean(parts[7]),
                                parts[8],
                                Long.parseLong(parts[9]),
                                parts.length > 10 ? unescapeField(parts[10]) : null
                        ));
                    } catch (NumberFormatException ignored) {}
                }
            }
        } catch (IOException e) {
            System.err.println("加载下载历史失败: " + e.getMessage());
        }
        return records;
    }

    /**
     * 获取已完成下载的总数
     */
    public static int getCompletedCount() {
        int count = 0;
        for (DownloadRecord r : loadDownloadHistory()) {
            if ("完成".equals(r.status)) count++;
        }
        return count;
    }

    /**
     * 清除下载历史
     */
    public static synchronized void clearHistory() {
        HISTORY_FILE.delete();
    }

    private static long getNextHistoryId() {
        List<DownloadRecord> records = loadDownloadHistory();
        long maxId = 0;
        for (DownloadRecord r : records) {
            if (r.id > maxId) maxId = r.id;
        }
        return maxId + 1;
    }

    // ==================== 用户设置 ====================

    /**
     * 保存单个设置项
     */
    public static synchronized void saveSetting(String key, String value) {
        Properties props = loadAllSettings();
        if (value == null) {
            props.remove(key);
        } else {
            props.setProperty(key, value);
        }
        try (FileOutputStream fos = new FileOutputStream(SETTINGS_FILE);
             OutputStreamWriter osw = new OutputStreamWriter(fos, StandardCharsets.UTF_8)) {
            props.store(osw, "MultiThreadDownloader Settings");
        } catch (IOException e) {
            System.err.println("保存设置失败: " + e.getMessage());
        }
    }

    /**
     * 读取单个设置项
     */
    public static String loadSetting(String key, String defaultValue) {
        Properties props = loadAllSettings();
        return props.getProperty(key, defaultValue);
    }

    /**
     * 批量保存设置
     */
    public static synchronized void saveSettings(Map<String, String> settings) {
        Properties props = loadAllSettings();
        for (Map.Entry<String, String> e : settings.entrySet()) {
            if (e.getValue() == null) {
                props.remove(e.getKey());
            } else {
                props.setProperty(e.getKey(), e.getValue());
            }
        }
        try (FileOutputStream fos = new FileOutputStream(SETTINGS_FILE);
             OutputStreamWriter osw = new OutputStreamWriter(fos, StandardCharsets.UTF_8)) {
            props.store(osw, "MultiThreadDownloader Settings");
        } catch (IOException ex) {
            System.err.println("保存设置失败: " + ex.getMessage());
        }
    }

    private static Properties loadAllSettings() {
        Properties props = new Properties();
        if (SETTINGS_FILE.exists()) {
            try (FileInputStream fis = new FileInputStream(SETTINGS_FILE);
                 InputStreamReader isr = new InputStreamReader(fis, StandardCharsets.UTF_8)) {
                props.load(isr);
            } catch (IOException e) {
                System.err.println("加载设置失败: " + e.getMessage());
            }
        }
        return props;
    }

    // ==================== 代理池持久化 ====================

    /**
     * 保存代理池到文件
     */
    public static synchronized void saveProxyPool(List<MultiThreadDownloader.ProxyInfo> pool) {
        try (PrintWriter pw = new PrintWriter(
                new OutputStreamWriter(new FileOutputStream(PROXY_POOL_FILE), StandardCharsets.UTF_8))) {
            for (MultiThreadDownloader.ProxyInfo pi : pool) {
                // 格式: type:host:port:user:pass:failCount
                pw.println(String.join(":",
                        pi.type.name(),
                        pi.host,
                        String.valueOf(pi.port),
                        pi.username != null ? pi.username : "",
                        pi.password != null ? pi.password : "",
                        String.valueOf(pi.failCount)
                ));
            }
        } catch (IOException e) {
            System.err.println("保存代理池失败: " + e.getMessage());
        }
    }

    /**
     * 从文件加载代理池
     */
    public static synchronized List<MultiThreadDownloader.ProxyInfo> loadProxyPool() {
        List<MultiThreadDownloader.ProxyInfo> pool = new ArrayList<>();
        if (!PROXY_POOL_FILE.exists()) return pool;

        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(PROXY_POOL_FILE), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;
                String[] parts = line.split(":", 6);
                try {
                    if (parts.length >= 3) {
                        java.net.Proxy.Type type = "SOCKS".equalsIgnoreCase(parts[0]) ?
                                java.net.Proxy.Type.SOCKS : java.net.Proxy.Type.HTTP;
                        MultiThreadDownloader.ProxyInfo pi = new MultiThreadDownloader.ProxyInfo(
                                parts[1].trim(),
                                Integer.parseInt(parts[2].trim()),
                                type,
                                parts.length > 3 && !parts[3].isEmpty() ? parts[3] : null,
                                parts.length > 4 && !parts[4].isEmpty() ? parts[4] : null
                        );
                        if (parts.length > 5) {
                            pi.failCount = Integer.parseInt(parts[5]);
                        }
                        pool.add(pi);
                    }
                } catch (NumberFormatException ignored) {}
            }
        } catch (IOException e) {
            System.err.println("加载代理池失败: " + e.getMessage());
        }
        return pool;
    }

    // ==================== 断点恢复状态 ====================

    /** 单个分段文件的恢复信息 */
    public static class PartResumeInfo {
        public final int partIndex;
        public final long startPos;
        public final long endPos;
        public final long downloadedBytes;
        public final String tempFilePath;

        public PartResumeInfo(int partIndex, long startPos, long endPos,
                             long downloadedBytes, String tempFilePath) {
            this.partIndex = partIndex;
            this.startPos = startPos;
            this.endPos = endPos;
            this.downloadedBytes = downloadedBytes;
            this.tempFilePath = tempFilePath;
        }
    }

    /** 完整的恢复状态 */
    public static class ResumeState {
        public final String url;
        public final String savePath;
        public final int threadCount;
        public final long fileSize;
        public final long totalDownloaded;
        public final String userAgent;
        public final String cookie;
        public final boolean aggressiveMode;
        public final String proxyHost;
        public final int proxyPort;
        public final List<PartResumeInfo> parts;

        public ResumeState(String url, String savePath, int threadCount, long fileSize,
                          long totalDownloaded, String userAgent, String cookie,
                          boolean aggressiveMode, String proxyHost, int proxyPort,
                          List<PartResumeInfo> parts) {
            this.url = url;
            this.savePath = savePath;
            this.threadCount = threadCount;
            this.fileSize = fileSize;
            this.totalDownloaded = totalDownloaded;
            this.userAgent = userAgent;
            this.cookie = cookie;
            this.aggressiveMode = aggressiveMode;
            this.proxyHost = proxyHost;
            this.proxyPort = proxyPort;
            this.parts = parts != null ? parts : new ArrayList<>();
        }

        public boolean isValid() {
            if (url == null || savePath == null) return false;
            // 检查分段文件是否存在
            for (PartResumeInfo p : parts) {
                File f = new File(p.tempFilePath);
                if (!f.exists() || f.length() < p.downloadedBytes) return false;
            }
            return true;
        }

        public boolean hasPartialProgress() {
            return totalDownloaded > 0;
        }
    }

    /**
     * 保存断点恢复状态
     */
    public static synchronized void saveResumeState(ResumeState state) {
        try (PrintWriter pw = new PrintWriter(
                new OutputStreamWriter(new FileOutputStream(RESUME_FILE), StandardCharsets.UTF_8))) {
            pw.println("url=" + state.url);
            pw.println("savePath=" + state.savePath);
            pw.println("threadCount=" + state.threadCount);
            pw.println("fileSize=" + state.fileSize);
            pw.println("totalDownloaded=" + state.totalDownloaded);
            pw.println("userAgent=" + (state.userAgent != null ? state.userAgent : ""));
            pw.println("cookie=" + (state.cookie != null ? state.cookie : ""));
            pw.println("aggressiveMode=" + state.aggressiveMode);
            pw.println("proxyHost=" + (state.proxyHost != null ? state.proxyHost : ""));
            pw.println("proxyPort=" + state.proxyPort);
            pw.println("partsCount=" + state.parts.size());
            for (PartResumeInfo p : state.parts) {
                pw.println(String.format("part=%d,%d,%d,%d,%s",
                        p.partIndex, p.startPos, p.endPos,
                        p.downloadedBytes, p.tempFilePath));
            }
        } catch (IOException e) {
            System.err.println("保存恢复状态失败: " + e.getMessage());
        }
    }

    /**
     * 加载断点恢复状态
     */
    public static synchronized ResumeState loadResumeState() {
        if (!RESUME_FILE.exists()) return null;

        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(RESUME_FILE), StandardCharsets.UTF_8))) {
            String url = null, savePath = null, userAgent = null, cookie = null;
            String proxyHost = "";
            int threadCount = 4, proxyPort = 0;
            long fileSize = 0, totalDownloaded = 0;
            boolean aggressiveMode = false;
            List<PartResumeInfo> parts = new ArrayList<>();

            String line;
            while ((line = br.readLine()) != null) {
                int eqIdx = line.indexOf('=');
                if (eqIdx < 0) continue;
                String key = line.substring(0, eqIdx).trim();
                String value = line.substring(eqIdx + 1).trim();

                switch (key) {
                    case "url": url = value; break;
                    case "savePath": savePath = value; break;
                    case "threadCount": threadCount = Integer.parseInt(value); break;
                    case "fileSize": fileSize = Long.parseLong(value); break;
                    case "totalDownloaded": totalDownloaded = Long.parseLong(value); break;
                    case "userAgent": userAgent = value.isEmpty() ? null : value; break;
                    case "cookie": cookie = value.isEmpty() ? null : value; break;
                    case "aggressiveMode": aggressiveMode = Boolean.parseBoolean(value); break;
                    case "proxyHost": proxyHost = value; break;
                    case "proxyPort": proxyPort = Integer.parseInt(value); break;
                    case "part":
                        String[] pParts = value.split(",", 5);
                        if (pParts.length >= 5) {
                            long partStart = Long.parseLong(pParts[1]);
                            long partEnd = Long.parseLong(pParts[2]);
                            // 验证分段范围的合法性（防止 fileSize=0 导致 end=-1）
                            if (partEnd >= partStart) {
                                parts.add(new PartResumeInfo(
                                        Integer.parseInt(pParts[0]),
                                        partStart,
                                        partEnd,
                                        Long.parseLong(pParts[3]),
                                        pParts[4]
                                ));
                            }
                        }
                        break;
                }
            }

            if (url != null && savePath != null) {
                return new ResumeState(url, savePath, threadCount, fileSize,
                        totalDownloaded, userAgent, cookie, aggressiveMode,
                        proxyHost, proxyPort, parts);
            }
        } catch (Exception e) {
            System.err.println("加载恢复状态失败: " + e.getMessage());
        }
        return null;
    }

    /**
     * 删除断点恢复状态（下载完成后清理）
     */
    public static synchronized void deleteResumeState() {
        RESUME_FILE.delete();
    }

    // ==================== 下载队列状态 ====================

    /**
     * 保存下载队列状态
     * 格式: url|savePath|status
     */
    public static synchronized void saveQueueState(List<MultiThreadDownloader.QueueItem> items) {
        try (PrintWriter pw = new PrintWriter(
                new OutputStreamWriter(new FileOutputStream(QUEUE_STATE_FILE), StandardCharsets.UTF_8))) {
            for (MultiThreadDownloader.QueueItem item : items) {
                pw.println(String.join("\t",
                        escapeField(item.url),
                        escapeField(item.savePath),
                        item.status,
                        String.valueOf(item.threadCount)
                ));
            }
        } catch (IOException e) {
            System.err.println("保存队列状态失败: " + e.getMessage());
        }
    }

    /**
     * 加载下载队列状态
     */
    public static synchronized List<MultiThreadDownloader.QueueItem> loadQueueState() {
        List<MultiThreadDownloader.QueueItem> items = new ArrayList<>();
        if (!QUEUE_STATE_FILE.exists()) return items;

        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(QUEUE_STATE_FILE), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;
                String[] parts = line.split("\t", 4);
                if (parts.length >= 2) {
                    String url = unescapeField(parts[0]);
                    String path = unescapeField(parts[1]);
                    String status = parts.length > 2 ? parts[2] : "等待";
                    int tc = parts.length > 3 ? Integer.parseInt(parts[3]) : 4;
                    MultiThreadDownloader.QueueItem item = new MultiThreadDownloader.QueueItem(url, path, tc);
                    item.status = status;
                    items.add(item);
                }
            }
        } catch (Exception e) {
            System.err.println("加载队列状态失败: " + e.getMessage());
        }
        return items;
    }

    /**
     * 删除队列状态文件
     */
    public static synchronized void deleteQueueState() {
        QUEUE_STATE_FILE.delete();
    }

    // ==================== 工具方法 ====================

    /** 转义字段中的制表符和换行符 */
    private static String escapeField(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\t", "\\t")
                .replace("\n", "\\n")
                .replace("\r", "\\r");
    }

    /** 反转义（使用临时占位符避免 \\t 被错误反转义为制表符） */
    private static String unescapeField(String s) {
        if (s == null) return "";
        // 先用占位符替换 \\，防止 \\t 等组合被错误反转义
        s = s.replace("\\\\", "\0ESC\0");  // \\ → 占位符
        s = s.replace("\\t", "\t");
        s = s.replace("\\n", "\n");
        s = s.replace("\\r", "\r");
        s = s.replace("\0ESC\0", "\\"); // 占位符 → \
        return s;
    }

    /**
     * 获取当前时间戳（ISO格式）
     */
    public static String nowTimestamp() {
        return LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
    }

    /**
     * 获取配置目录路径
     */
    public static File getConfigDir() {
        return CONFIG_DIR;
    }
}
