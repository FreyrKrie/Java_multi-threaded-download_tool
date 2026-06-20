import javax.swing.*;
import javax.swing.border.*;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.List;

/**
 * 多线程下载工具 - 图形界面
 * 支持：自定义 User-Agent、请求头、代理设置、暂停/取消
 */
public class DownloaderGUI extends JFrame {

    // ================== UI 组件 ==================

    // 基本设置
    private JTextField urlField;
    private JTextField savePathField;
    private JButton browseButton;
    private JButton crawlButton;
    private JComboBox<Integer> threadCombo;

    // 高级设置
    private JTextField userAgentField;
    private JTextArea customHeadersArea;
    private JTextField cookieField;

    // 连接设置
    private JComboBox<String> maxSegmentCombo;

    // 代理设置
    private JCheckBox proxyEnabledCheck;
    private JComboBox<String> proxyTypeCombo;
    private JTextField proxyHostField;
    private JSpinner proxyPortSpinner;
    private JTextField proxyUserField;
    private JPasswordField proxyPasswordField;

    // 激进模式
    private JCheckBox aggressiveCheck;
    private JTextArea ipPoolArea;

    // 进度和状态
    private JProgressBar progressBar;
    private JLabel statusLabel;
    private JLabel speedLabel;
    private JLabel etaLabel;
    private JLabel sizeLabel;

    // 控制按钮
    private JButton startButton;
    private JButton pauseButton;
    private JButton cancelButton;

    // 日志
    private JTextArea logArea;
    private JComboBox<String> logLevelFilter;
    private JButton exportDiagButton;

    /** 存储所有日志条目（用于级别筛选） */
    private final List<String[]> logEntries = new ArrayList<>(); // 每项: [level, message, fullLine]
    private static final String[] LOG_LEVELS = {"全部", "INFO", "WARN", "ERROR"};

    // 下载队列
    private DefaultListModel<String> queueListModel;
    private JList<String> queueList;
    private JButton addToQueueButton;
    private JButton removeQueueButton;
    private JButton clearQueueButton;
    private JButton startQueueButton;

    // 分段状态
    private JTable segmentTable;
    private javax.swing.table.DefaultTableModel segmentTableModel;

    // Cookie 导入
    private JButton importCookieButton;

    // 代理测试
    private JButton testProxyButton;

    // 测速
    private JButton speedTestButton;

    // 语言
    private JComboBox<String> languageCombo;
    private String currentLang = "zh";
    
    /** 需要动态更新的国际化组件注册表 */
    private final Map<String, java.util.List<Object>> i18nRegistry = new LinkedHashMap<>();
    
    /** 标签页面板（语言切换时需更新标题） */
    private JTabbedPane tabbedPane;
    
    /** 注册一个需要国际化更新的组件（JLabel, JButton, JCheckBox, TitledBorder等） */
    private void regI18n(String key, Object component) {
        i18nRegistry.computeIfAbsent(key, k -> new ArrayList<>()).add(component);
    }
    
    /** 设置带国际化的 TitledBorder */
    private javax.swing.border.TitledBorder i18nBorder(String key) {
        javax.swing.border.TitledBorder border = BorderFactory.createTitledBorder(i18n(key));
        regI18n(key, border);
        return border;
    }
    
    /** 创建带国际化的 JLabel */
    private JLabel i18nLabel(String key) {
        JLabel label = new JLabel(i18n(key));
        regI18n(key, label);
        return label;
    }
    
    /** 创建带国际化的 JButton */
    private JButton i18nButton(String key) {
        JButton btn = new JButton(i18n(key));
        regI18n(key, btn);
        return btn;
    }
    
    /** 创建带国际化的 JCheckBox */
    private JCheckBox i18nCheckBox(String key) {
        JCheckBox cb = new JCheckBox(i18n(key));
        regI18n(key, cb);
        return cb;
    }
    
    /** 应用语言到所有注册的组件 */
    private void applyI18n() {
        for (Map.Entry<String, java.util.List<Object>> entry : i18nRegistry.entrySet()) {
            String text = i18n(entry.getKey());
            for (Object comp : entry.getValue()) {
                if (comp instanceof JLabel) {
                    ((JLabel) comp).setText(text);
                } else if (comp instanceof JButton) {
                    ((JButton) comp).setText(text);
                } else if (comp instanceof JCheckBox) {
                    ((JCheckBox) comp).setText(text);
                } else if (comp instanceof javax.swing.border.TitledBorder) {
                    ((javax.swing.border.TitledBorder) comp).setTitle(text);
                }
            }
        }
        // 更新标签页标题
        if (tabbedPane != null) {
            String[][] tabKeys = {
                {"📥 ", "downloadTab"},
                {"⚙ ", "advancedTab"},
                {"🔒 ", "proxyTab"},
                {"📋 ", "queueTab"},
                {"📜 ", "logTab"}
            };
            for (int i = 0; i < tabKeys.length && i < tabbedPane.getTabCount(); i++) {
                tabbedPane.setTitleAt(i, tabKeys[i][0] + i18n(tabKeys[i][1]));
            }
        }
        // 重新绘制
        SwingUtilities.updateComponentTreeUI(this);
    }
    private static final Map<String, Map<String, String>> I18N = new LinkedHashMap<>();
    static {
        Map<String, String> zh = new LinkedHashMap<>();
        zh.put("title", "多线程下载工具");
        zh.put("basic", "基本设置");
        zh.put("url", "下载地址:");
        zh.put("crawl", "🔍 爬取");
        zh.put("savePath", "保存路径:");
        zh.put("browse", "浏览...");
        zh.put("threads", "线程数量:");
        zh.put("advanced", "高级设置");
        zh.put("userAgent", "User-Agent:");
        zh.put("customHeaders", "自定义请求头:");
        zh.put("cookie", "Cookie:");
        zh.put("importCookie", "🍪 导入");
        zh.put("connection", "连接设置");
        zh.put("maxSegment", "单连接大小限制:");
        zh.put("proxy", "代理设置");
        zh.put("enableProxy", "启用代理");
        zh.put("proxyTest", "🔍 测试");
        zh.put("proxyType", "代理类型:");
        zh.put("proxyHost", "代理地址:");
        zh.put("proxyPort", "端口:");
        zh.put("proxyUser", "代理用户名:");
        zh.put("proxyPass", "密码:");
        zh.put("aggressive", "激进模式 (绕过检测 + IP池轮换)");
        zh.put("enableAggressive", "启用激进模式（随机UA + 浏览器指纹伪装 + IP轮换）");
        zh.put("ipPool", "IP代理池:");
        zh.put("queue", "下载队列 (批量下载)");
        zh.put("addQueue", "➕ 添加到队列");
        zh.put("removeQueue", "➖ 移除选中");
        zh.put("clearQueue", "✖ 清空");
        zh.put("startQueue", "▶ 批量下载");
        zh.put("progress", "下载进度");
        zh.put("start", "开始下载");
        zh.put("pause", "暂停");
        zh.put("cancel", "取消");
        zh.put("log", "日志");
        zh.put("clearLog", "清除日志");
        zh.put("speedTest", "⚡ 测速");
        zh.put("exportDiag", "📦 导出诊断");
        zh.put("langLabel", "语言:");
        zh.put("downloadTab", "下载");
        zh.put("advancedTab", "高级");
        zh.put("proxyTab", "代理");
        zh.put("queueTab", "队列");
        zh.put("logTab", "日志");
        zh.put("waiting", "等待开始...");
        zh.put("connecting", "连接中...");
        zh.put("cancelled", "已取消");
        zh.put("downloadComplete", "下载完成");
        zh.put("queueProgress", "队列下载中...");
        zh.put("escalating403", "403-提权中...");
        zh.put("escalationFailed", "失败(403-提权失败)");
        I18N.put("zh", zh);

        Map<String, String> en = new LinkedHashMap<>();
        en.put("title", "Multi-Thread Downloader");
        en.put("basic", "Basic Settings");
        en.put("url", "URL:");
        en.put("crawl", "🔍 Crawl");
        en.put("savePath", "Save Path:");
        en.put("browse", "Browse...");
        en.put("threads", "Threads:");
        en.put("advanced", "Advanced Settings");
        en.put("userAgent", "User-Agent:");
        en.put("customHeaders", "Custom Headers:");
        en.put("cookie", "Cookie:");
        en.put("importCookie", "🍪 Import");
        en.put("connection", "Connection Settings");
        en.put("maxSegment", "Segment Size Limit:");
        en.put("proxy", "Proxy Settings");
        en.put("enableProxy", "Enable Proxy");
        en.put("proxyTest", "🔍 Test");
        en.put("proxyType", "Proxy Type:");
        en.put("proxyHost", "Proxy Host:");
        en.put("proxyPort", "Port:");
        en.put("proxyUser", "Username:");
        en.put("proxyPass", "Password:");
        en.put("aggressive", "Aggressive Mode (Anti-Detection + IP Rotation)");
        en.put("enableAggressive", "Enable Aggressive Mode (Random UA + Fingerprint + IP Rotation)");
        en.put("ipPool", "IP Proxy Pool:");
        en.put("queue", "Download Queue (Batch)");
        en.put("addQueue", "➕ Add to Queue");
        en.put("removeQueue", "➖ Remove");
        en.put("clearQueue", "✖ Clear");
        en.put("startQueue", "▶ Batch Download");
        en.put("progress", "Progress");
        en.put("start", "Start Download");
        en.put("pause", "Pause");
        en.put("cancel", "Cancel");
        en.put("log", "Log");
        en.put("clearLog", "Clear Log");
        en.put("speedTest", "⚡ Speed Test");
        en.put("exportDiag", "📦 Export Diagnostics");
        en.put("langLabel", "Language:");
        en.put("downloadTab", "Download");
        en.put("advancedTab", "Advanced");
        en.put("proxyTab", "Proxy");
        en.put("queueTab", "Queue");
        en.put("logTab", "Log");
        en.put("waiting", "Waiting...");
        en.put("connecting", "Connecting...");
        en.put("cancelled", "Cancelled");
        en.put("downloadComplete", "Download Complete");
        en.put("queueProgress", "Queue downloading...");
        en.put("escalating403", "403-Escalating...");
        en.put("escalationFailed", "Failed(403-Escalation)");
        I18N.put("en", en);
    }

    private String i18n(String key) {
        Map<String, String> lang = I18N.getOrDefault(currentLang, I18N.get("zh"));
        return lang.getOrDefault(key, key);
    }

    // 下载器实例
    private MultiThreadDownloader downloader;
    private Thread downloadThread;
    private volatile boolean isDownloading = false;

    public DownloaderGUI() {
        super("多线程下载工具");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(820, 750);
        setLocationRelativeTo(null);
        setMinimumSize(new Dimension(650, 600));

        // 初始化配置目录
        MultiThreadDownloader.ensureDirectories();

        initUI();
    }

    private void initUI() {
        JPanel mainPanel = new JPanel(new BorderLayout(5, 5));
        mainPanel.setBorder(new EmptyBorder(6, 6, 6, 6));

        // 顶部：语言切换条
        JPanel langBar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 2));
        langBar.add(i18nLabel("langLabel"));
        languageCombo = new JComboBox<>(new String[]{"中文", "English"});
        languageCombo.setToolTipText("切换界面语言 / Switch Language");
        languageCombo.addActionListener(e -> switchLanguage());
        langBar.add(languageCombo);
        mainPanel.add(langBar, BorderLayout.NORTH);

        // 中央：标签页分区
        tabbedPane = new JTabbedPane(JTabbedPane.TOP);
        tabbedPane.setFont(tabbedPane.getFont().deriveFont(13f));

        tabbedPane.addTab("📥 " + i18n("downloadTab"), createDownloadTab());
        tabbedPane.addTab("⚙ " + i18n("advancedTab"), createAdvancedTab());
        tabbedPane.addTab("🔒 " + i18n("proxyTab"), createProxyTab());
        tabbedPane.addTab("📋 " + i18n("queueTab"), createQueueTab());
        tabbedPane.addTab("📜 " + i18n("logTab"), createLogTab());

        mainPanel.add(tabbedPane, BorderLayout.CENTER);
        setContentPane(mainPanel);
    }

    // ================== Tab 1: 下载 ==================

    private JPanel createDownloadTab() {
        JPanel panel = new JPanel(new BorderLayout(6, 6));
        panel.setBorder(new EmptyBorder(8, 4, 4, 4));

        // 上部：基本设置
        panel.add(createBasicPanel(), BorderLayout.NORTH);

        // 下部：进度面板（进度条、状态、控制按钮、分段表格）
        panel.add(createProgressPanel(), BorderLayout.CENTER);

        return panel;
    }

    // ================== Tab 2: 高级设置 ==================

    private JPanel createAdvancedTab() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBorder(new EmptyBorder(8, 4, 4, 4));

        panel.add(createAdvancedPanel());
        panel.add(Box.createVerticalStrut(8));
        panel.add(createConnectionPanel());
        panel.add(Box.createVerticalGlue());

        return panel;
    }

    // ================== Tab 3: 代理设置 ==================

    private JPanel createProxyTab() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBorder(new EmptyBorder(8, 4, 4, 4));

        panel.add(createProxyPanel());
        panel.add(Box.createVerticalStrut(8));
        panel.add(createAggressivePanel());
        panel.add(Box.createVerticalGlue());

        return panel;
    }

    // ================== Tab 4: 下载队列 ==================

    private JPanel createQueueTab() {
        JPanel panel = new JPanel(new BorderLayout(6, 6));
        panel.setBorder(new EmptyBorder(8, 4, 4, 4));

        panel.add(createQueuePanel(), BorderLayout.CENTER);

        // 底部提示
        JLabel hint = new JLabel("提示: 队列格式为 保存路径 | URL，可从爬取结果或手动添加");
        hint.setFont(hint.getFont().deriveFont(Font.ITALIC, 11f));
        hint.setForeground(Color.GRAY);
        panel.add(hint, BorderLayout.SOUTH);

        return panel;
    }

    // ================== Tab 5: 日志 ==================

    private JPanel createLogTab() {
        JPanel panel = new JPanel(new BorderLayout(6, 6));
        panel.setBorder(new EmptyBorder(8, 4, 4, 4));

        panel.add(createLogPanel(), BorderLayout.CENTER);

        return panel;
    }

    // ================== 基本设置面板 ==================

    private JPanel createBasicPanel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(i18nBorder("basic"));
        GridBagConstraints gc = new GridBagConstraints();
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.insets = new Insets(3, 6, 3, 6);

        // URL
        gc.gridx = 0; gc.gridy = 0; gc.weightx = 0;
        panel.add(i18nLabel("url"), gc);
        gc.gridx = 1; gc.weightx = 1;
        urlField = new JTextField();
        urlField.setToolTipText("输入要下载的文件 URL");
        panel.add(urlField, gc);
        gc.gridx = 2; gc.weightx = 0;
        crawlButton = i18nButton("crawl");
        crawlButton.setToolTipText("爬取网页中的可下载资源链接");
        crawlButton.addActionListener(e -> crawlWebsite());
        panel.add(crawlButton, gc);

        // 保存路径
        gc.gridx = 0; gc.gridy = 1; gc.weightx = 0; gc.gridwidth = 1;
        panel.add(i18nLabel("savePath"), gc);
        gc.gridx = 1; gc.weightx = 1;
        savePathField = new JTextField();
        savePathField.setToolTipText("文件保存的本地路径");
        panel.add(savePathField, gc);
        gc.gridx = 2; gc.weightx = 0;
        browseButton = i18nButton("browse");
        browseButton.addActionListener(e -> browseSavePath());
        panel.add(browseButton, gc);

        // 线程数
        gc.gridx = 0; gc.gridy = 2; gc.weightx = 0;
        panel.add(i18nLabel("threads"), gc);
        gc.gridx = 1; gc.weightx = 1; gc.gridwidth = 2;
        threadCombo = new JComboBox<>(new Integer[]{1, 2, 4, 8, 16, 32});
        threadCombo.setSelectedItem(4);
        threadCombo.setToolTipText("并发下载线程数（推荐 4-8，最大 32 防止资源耗尽）");
        panel.add(threadCombo, gc);

        // 测速按钮
        gc.gridx = 3; gc.gridy = 2; gc.weightx = 0; gc.gridwidth = 1;
        speedTestButton = i18nButton("speedTest");
        speedTestButton.setToolTipText("下载前测速并推荐最佳线程数");
        speedTestButton.addActionListener(e -> runSpeedTest());
        panel.add(speedTestButton, gc);

        return panel;
    }

    // ================== 高级设置面板 ==================

    private JPanel createAdvancedPanel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(i18nBorder("advanced"));
        GridBagConstraints gc = new GridBagConstraints();
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.insets = new Insets(3, 6, 3, 6);

        // User-Agent
        gc.gridx = 0; gc.gridy = 0; gc.weightx = 0;
        panel.add(i18nLabel("userAgent"), gc);
        gc.gridx = 1; gc.weightx = 1;
        userAgentField = new JTextField(
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
        );
        userAgentField.setToolTipText("自定义 User-Agent 请求头");
        panel.add(userAgentField, gc);

        // 自定义请求头
        gc.gridx = 0; gc.gridy = 1; gc.weightx = 0; gc.anchor = GridBagConstraints.NORTHWEST;
        panel.add(i18nLabel("customHeaders"), gc);
        gc.gridx = 1; gc.weightx = 1; gc.anchor = GridBagConstraints.CENTER;
        customHeadersArea = new JTextArea(2, 20);
        customHeadersArea.setToolTipText("每行一个请求头，格式: Header-Name: Header-Value");
        customHeadersArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JScrollPane headersScroll = new JScrollPane(customHeadersArea);
        headersScroll.setPreferredSize(new Dimension(0, 45));
        panel.add(headersScroll, gc);

        // Cookie
        gc.gridx = 0; gc.gridy = 2; gc.weightx = 0; gc.anchor = GridBagConstraints.WEST;
        panel.add(i18nLabel("cookie"), gc);
        gc.gridx = 1; gc.weightx = 1; gc.anchor = GridBagConstraints.CENTER;
        cookieField = new JTextField();
        cookieField.setToolTipText("Cookie 字符串，格式: key1=val1; key2=val2");
        panel.add(cookieField, gc);
        gc.gridx = 2; gc.weightx = 0;
        importCookieButton = i18nButton("importCookie");
        importCookieButton.setToolTipText("从浏览器导入 Cookie (Chrome/Firefox)");
        importCookieButton.addActionListener(e -> importBrowserCookies());
        panel.add(importCookieButton, gc);

        return panel;
    }

    // ================== 连接设置面板 ==================

    private JPanel createConnectionPanel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(i18nBorder("connection"));
        GridBagConstraints gc = new GridBagConstraints();
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.insets = new Insets(3, 6, 3, 6);

        // 单次连接大小限制
        gc.gridx = 0; gc.gridy = 0; gc.weightx = 0;
        panel.add(i18nLabel("maxSegment"), gc);
        gc.gridx = 1; gc.weightx = 1;
        maxSegmentCombo = new JComboBox<>(new String[]{
            "不限制", "1 MB", "5 MB", "10 MB", "50 MB", "100 MB", "500 MB", "1 GB"
        });
        maxSegmentCombo.setSelectedIndex(0);
        maxSegmentCombo.setToolTipText("限制每个下载分段的最大字节数，防止单连接占用过多带宽");
        panel.add(maxSegmentCombo, gc);

        // 连接协议说明
        gc.gridx = 0; gc.gridy = 1; gc.weightx = 1; gc.gridwidth = 2;
        JLabel hintLabel = new JLabel("协议由 URL 自动判断 (http/https); 连接超时 10s, 读取超时 30s");
        hintLabel.setFont(hintLabel.getFont().deriveFont(Font.ITALIC, 11f));
        hintLabel.setForeground(Color.GRAY);
        panel.add(hintLabel, gc);

        return panel;
    }

    // ================== 代理设置面板 ==================

    private JPanel createProxyPanel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(i18nBorder("proxy"));
        GridBagConstraints gc = new GridBagConstraints();
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.insets = new Insets(3, 6, 3, 6);

        // 启用代理
        gc.gridx = 0; gc.gridy = 0; gc.weightx = 0; gc.gridwidth = 3;
        proxyEnabledCheck = i18nCheckBox("enableProxy");
        proxyEnabledCheck.addActionListener(e -> toggleProxyFields());
        panel.add(proxyEnabledCheck, gc);
        gc.gridx = 3; gc.weightx = 0; gc.gridwidth = 1;
        testProxyButton = i18nButton("proxyTest");
        testProxyButton.setToolTipText("测试代理可用性与延迟");
        testProxyButton.addActionListener(e -> testCurrentProxy());
        panel.add(testProxyButton, gc);

        // 代理类型
        gc.gridx = 0; gc.gridy = 1; gc.weightx = 0; gc.gridwidth = 1;
        panel.add(i18nLabel("proxyType"), gc);
        gc.gridx = 1; gc.weightx = 1; gc.gridwidth = 2;
        proxyTypeCombo = new JComboBox<>(new String[]{"HTTP", "SOCKS"});
        panel.add(proxyTypeCombo, gc);

        // 代理地址
        gc.gridx = 0; gc.gridy = 2; gc.weightx = 0; gc.gridwidth = 1;
        panel.add(i18nLabel("proxyHost"), gc);
        gc.gridx = 1; gc.weightx = 1;
        proxyHostField = new JTextField();
        proxyHostField.setToolTipText("代理服务器地址，例如 127.0.0.1");
        panel.add(proxyHostField, gc);
        gc.gridx = 2; gc.weightx = 0;
        panel.add(i18nLabel("proxyPort"), gc);

        // 代理端口
        gc.gridx = 3; gc.weightx = 0.3;
        SpinnerNumberModel portModel = new SpinnerNumberModel(7890, 1, 65535, 1);
        proxyPortSpinner = new JSpinner(portModel);
        panel.add(proxyPortSpinner, gc);

        // 代理认证
        gc.gridx = 0; gc.gridy = 3; gc.weightx = 0; gc.gridwidth = 1;
        panel.add(i18nLabel("proxyUser"), gc);
        gc.gridx = 1; gc.weightx = 1;
        proxyUserField = new JTextField();
        proxyUserField.setToolTipText("代理认证用户名（可选）");
        panel.add(proxyUserField, gc);
        gc.gridx = 2; gc.weightx = 0;
        panel.add(i18nLabel("proxyPass"), gc);
        gc.gridx = 3; gc.weightx = 0.3;
        proxyPasswordField = new JPasswordField();
        panel.add(proxyPasswordField, gc);

        // 初始禁用代理字段
        toggleProxyFields();

        return panel;
    }

    // ================== 激进模式面板 ==================

    private JPanel createAggressivePanel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(i18nBorder("aggressive"));
        GridBagConstraints gc = new GridBagConstraints();
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.insets = new Insets(3, 6, 3, 6);

        // 启用激进模式
        gc.gridx = 0; gc.gridy = 0; gc.weightx = 0; gc.gridwidth = 3;
        aggressiveCheck = i18nCheckBox("enableAggressive");
        aggressiveCheck.addActionListener(e -> toggleAggressiveFields());
        panel.add(aggressiveCheck, gc);

        // IP代理池
        gc.gridx = 0; gc.gridy = 1; gc.weightx = 0; gc.gridwidth = 1; gc.anchor = GridBagConstraints.NORTHWEST;
        panel.add(i18nLabel("ipPool"), gc);
        gc.gridx = 1; gc.weightx = 1; gc.gridwidth = 2;
        ipPoolArea = new JTextArea(3, 20);
        ipPoolArea.setToolTipText("每行一个代理，格式: host:port 或 HTTP:host:port 或 SOCKS:host:port:user:pass");
        ipPoolArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JScrollPane ipPoolScroll = new JScrollPane(ipPoolArea);
        ipPoolScroll.setPreferredSize(new Dimension(0, 60));
        panel.add(ipPoolScroll, gc);

        // 说明标签
        gc.gridx = 0; gc.gridy = 2; gc.weightx = 1; gc.gridwidth = 3;
        JLabel hintLabel = new JLabel("说明: 内置20个User-Agent随机轮换，模拟浏览器请求头，自动回退失败代理");
        hintLabel.setFont(hintLabel.getFont().deriveFont(Font.ITALIC, 11f));
        hintLabel.setForeground(Color.GRAY);
        panel.add(hintLabel, gc);

        // 初始禁用
        toggleAggressiveFields();

        return panel;
    }

    // ================== 下载队列面板 ==================

    private JPanel createQueuePanel() {
        JPanel panel = new JPanel(new BorderLayout(4, 4));
        panel.setBorder(i18nBorder("queue"));

        queueListModel = new DefaultListModel<>();
        queueList = new JList<>(queueListModel);
        queueList.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
        JScrollPane queueScroll = new JScrollPane(queueList);
        queueScroll.setPreferredSize(new Dimension(0, 80));
        panel.add(queueScroll, BorderLayout.CENTER);

        // 按钮
        JPanel btnPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        addToQueueButton = i18nButton("addQueue");
        addToQueueButton.setToolTipText("将当前URL和设置添加到下载队列");
        addToQueueButton.addActionListener(e -> addCurrentToQueue());
        btnPanel.add(addToQueueButton);

        removeQueueButton = i18nButton("removeQueue");
        removeQueueButton.addActionListener(e -> {
            int idx = queueList.getSelectedIndex();
            if (idx >= 0) queueListModel.remove(idx);
        });
        btnPanel.add(removeQueueButton);

        clearQueueButton = i18nButton("clearQueue");
        clearQueueButton.addActionListener(e -> queueListModel.clear());
        btnPanel.add(clearQueueButton);

        startQueueButton = i18nButton("startQueue");
        startQueueButton.setFont(startQueueButton.getFont().deriveFont(Font.BOLD));
        startQueueButton.addActionListener(e -> startQueueDownload());
        btnPanel.add(startQueueButton);

        panel.add(btnPanel, BorderLayout.SOUTH);
        return panel;
    }

    // ================== 进度面板 ==================

    private JPanel createProgressPanel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(i18nBorder("progress"));
        GridBagConstraints gc = new GridBagConstraints();
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.insets = new Insets(4, 6, 4, 6);

        // 进度条
        gc.gridx = 0; gc.gridy = 0; gc.weightx = 1; gc.gridwidth = 4;
        progressBar = new JProgressBar(0, 100);
        progressBar.setString(i18n("waiting"));
        progressBar.setStringPainted(true);
        progressBar.setPreferredSize(new Dimension(0, 28));
        panel.add(progressBar, gc);

        // 状态标签
        gc.gridx = 0; gc.gridy = 1; gc.weightx = 0.5; gc.gridwidth = 1;
        statusLabel = new JLabel("状态: 就绪");
        panel.add(statusLabel, gc);

        gc.gridx = 1; gc.weightx = 0.3;
        sizeLabel = new JLabel("大小: --");
        panel.add(sizeLabel, gc);

        gc.gridx = 2; gc.weightx = 0.2;
        speedLabel = new JLabel("速度: --");
        panel.add(speedLabel, gc);

        gc.gridx = 3; gc.weightx = 0.2;
        etaLabel = new JLabel("剩余: --");
        panel.add(etaLabel, gc);

        // 控制按钮
        JPanel buttonPanel = new JPanel(new FlowLayout(FlowLayout.CENTER, 12, 0));
        startButton = i18nButton("start");
        startButton.setFont(startButton.getFont().deriveFont(Font.BOLD));
        startButton.addActionListener(e -> startDownload());

        pauseButton = i18nButton("pause");
        pauseButton.setEnabled(false);
        pauseButton.addActionListener(e -> togglePause());

        cancelButton = i18nButton("cancel");
        cancelButton.setEnabled(false);
        cancelButton.addActionListener(e -> cancelDownload());

        buttonPanel.add(startButton);
        buttonPanel.add(pauseButton);
        buttonPanel.add(cancelButton);

        gc.gridx = 0; gc.gridy = 2; gc.weightx = 1; gc.gridwidth = 4;
        panel.add(buttonPanel, gc);

        // 分段状态表格
        gc.gridx = 0; gc.gridy = 3; gc.weightx = 1; gc.weighty = 1; gc.gridwidth = 4;
        gc.fill = GridBagConstraints.BOTH;
        String[] segColumns = {"分段", "状态", "已下载", "总大小", "速度", "重试"};
        segmentTableModel = new javax.swing.table.DefaultTableModel(segColumns, 0) {
            @Override
            public boolean isCellEditable(int row, int col) { return false; }
        };
        segmentTable = new JTable(segmentTableModel);
        segmentTable.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
        segmentTable.setRowHeight(20);
        segmentTable.getColumnModel().getColumn(0).setPreferredWidth(40);
        segmentTable.getColumnModel().getColumn(1).setPreferredWidth(60);
        segmentTable.getColumnModel().getColumn(2).setPreferredWidth(80);
        segmentTable.getColumnModel().getColumn(3).setPreferredWidth(80);
        segmentTable.getColumnModel().getColumn(4).setPreferredWidth(80);
        segmentTable.getColumnModel().getColumn(5).setPreferredWidth(40);
        JScrollPane segScroll = new JScrollPane(segmentTable);
        segScroll.setPreferredSize(new Dimension(0, 80));
        panel.add(segScroll, gc);

        return panel;
    }

    // ================== 日志面板 ==================

    private JPanel createLogPanel() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(i18nBorder("log"));

        logArea = new JTextArea();
        logArea.setEditable(false);
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        logArea.setLineWrap(true);
        logArea.setWrapStyleWord(true);

        JScrollPane scroll = new JScrollPane(logArea);
        scroll.setPreferredSize(new Dimension(0, 150));
        panel.add(scroll, BorderLayout.CENTER);

        JButton clearLogButton = i18nButton("clearLog");
        clearLogButton.addActionListener(e -> { logArea.setText(""); logEntries.clear(); });
        JPanel btnPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT));

        btnPanel.add(new JLabel("级别:"));
        logLevelFilter = new JComboBox<>(LOG_LEVELS);
        logLevelFilter.setToolTipText("按日志级别筛选显示");
        logLevelFilter.addActionListener(e -> filterLogByLevel());
        btnPanel.add(logLevelFilter);

        exportDiagButton = i18nButton("exportDiag");
        exportDiagButton.setToolTipText("导出完整诊断包 (ZIP)");
        exportDiagButton.addActionListener(e -> exportDiagnostics());
        btnPanel.add(exportDiagButton);

        btnPanel.add(clearLogButton);
        panel.add(btnPanel, BorderLayout.SOUTH);

        return panel;
    }

    // ================== 交互逻辑 ==================

    private void browseSavePath() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("选择保存位置");
        chooser.setDialogType(JFileChooser.SAVE_DIALOG);

        // 如果当前有路径，定位到该目录
        String current = savePathField.getText().trim();
        if (!current.isEmpty()) {
            File f = new File(current);
            if (f.getParentFile() != null && f.getParentFile().exists()) {
                chooser.setCurrentDirectory(f.getParentFile());
                chooser.setSelectedFile(f);
            }
        }

        int result = chooser.showSaveDialog(this);
        if (result == JFileChooser.APPROVE_OPTION) {
            savePathField.setText(chooser.getSelectedFile().getAbsolutePath());
        }
    }

    private void toggleProxyFields() {
        boolean enabled = proxyEnabledCheck.isSelected();
        proxyTypeCombo.setEnabled(enabled);
        proxyHostField.setEnabled(enabled);
        proxyPortSpinner.setEnabled(enabled);
        proxyUserField.setEnabled(enabled);
        proxyPasswordField.setEnabled(enabled);
    }

    private void toggleAggressiveFields() {
        boolean enabled = aggressiveCheck.isSelected();
        ipPoolArea.setEnabled(enabled);
    }

    private void startDownload() {
        String url = urlField.getText().trim();
        if (url.isEmpty()) {
            JOptionPane.showMessageDialog(this, "请输入下载地址", "错误", JOptionPane.ERROR_MESSAGE);
            return;
        }

        String savePath = savePathField.getText().trim();
        if (savePath.isEmpty()) {
            savePath = extractFileName(url);
            savePathField.setText(savePath);
        }

        int threadCount = (Integer) threadCombo.getSelectedItem();

        // 创建下载器实例
        downloader = new MultiThreadDownloader(url, savePath, threadCount);

        // 设置 User-Agent
        String ua = userAgentField.getText().trim();
        downloader.setUserAgent(ua);

        // 设置自定义请求头
        Map<String, String> headers = parseCustomHeaders();
        if (!headers.isEmpty()) {
            downloader.setCustomHeaders(headers);
        }

        // 设置 Cookie
        String cookie = cookieField.getText().trim();
        if (!cookie.isEmpty()) {
            downloader.setCookie(cookie);
        }

        // 设置单连接大小限制
        String limitStr = (String) maxSegmentCombo.getSelectedItem();
        long maxSize = parseSizeLimit(limitStr);
        if (maxSize > 0) {
            downloader.setMaxSegmentSize(maxSize);
            appendLog("单连接大小限制: " + MultiThreadDownloader.formatFileSize(maxSize));
        }

        // 设置代理
        if (proxyEnabledCheck.isSelected()) {
            String proxyHost = proxyHostField.getText().trim();
            int proxyPort = (int) proxyPortSpinner.getValue();
            String proxyUser = proxyUserField.getText().trim();
            String proxyPass = new String(proxyPasswordField.getPassword());

            downloader.setProxy(proxyHost, proxyPort, proxyUser, proxyPass);

            String proxyTypeStr = (String) proxyTypeCombo.getSelectedItem();
            if ("SOCKS".equals(proxyTypeStr)) {
                downloader.setProxyType(Proxy.Type.SOCKS);
            } else {
                downloader.setProxyType(Proxy.Type.HTTP);
            }
        }

        // 设置激进模式
        boolean aggressive = aggressiveCheck.isSelected();
        downloader.setAggressiveMode(aggressive);
        if (aggressive) {
            String ipPoolText = ipPoolArea.getText().trim();
            if (!ipPoolText.isEmpty()) {
                downloader.setProxyPoolFromText(ipPoolText);
            }
            appendLog("激进模式已启用 - UA随机池 + 浏览器指纹伪装 + IP轮换");
        }

        // 设置回调
        downloader.setListener(new MultiThreadDownloader.DownloadListener() {
            @Override
            public void onStart(long fileSize, int threadCount) {
                SwingUtilities.invokeLater(() -> {
                    sizeLabel.setText("大小: " + MultiThreadDownloader.formatFileSize(fileSize));
                    statusLabel.setText("状态: 下载中");
                });
            }

            @Override
            public void onProgress(long downloaded, long fileSize, long speed, String eta) {
                SwingUtilities.invokeLater(() -> {
                    int percent = (int) Math.min((downloaded * 100) / Math.max(fileSize, 1), 100);
                    progressBar.setValue(percent);
                    progressBar.setString(percent + "% - " +
                            MultiThreadDownloader.formatFileSize(downloaded) + " / " +
                            MultiThreadDownloader.formatFileSize(fileSize));
                    speedLabel.setText("速度: " + MultiThreadDownloader.formatFileSize(speed) + "/s");
                    etaLabel.setText("剩余: " + eta);
                });
            }

            @Override
            public void onSegmentState(int segmentId, String state) {
                SwingUtilities.invokeLater(() -> updateSegmentTable());
            }

            @Override
            public void onSegmentDetail(int segmentId, long downloaded, long total, long speed, String status) {
                SwingUtilities.invokeLater(() -> updateSegmentTable());
            }

            @Override
            public void onLog(String message) {
                SwingUtilities.invokeLater(() -> appendLog("INFO", message));
            }

            @Override
            public void onLog(MultiThreadDownloader.LogLevel level, String message) {
                SwingUtilities.invokeLater(() -> appendLog(level.name(), message));
            }

            @Override
            public void onComplete(long totalTimeMs) {
                SwingUtilities.invokeLater(() -> {
                    progressBar.setValue(100);
                    progressBar.setString("100% - " + i18n("downloadComplete"));
                    statusLabel.setText("状态: 完成 ✓");
                    speedLabel.setText("耗时: " + formatTimeDisplay(totalTimeMs));
                    etaLabel.setText("");
                    setDownloadingState(false);
                    appendLog("✅ 下载完成！总耗时: " + formatTimeDisplay(totalTimeMs));
                });
            }

            @Override
            public void onError(String error) {
                SwingUtilities.invokeLater(() -> {
                    statusLabel.setText("状态: 失败 ✗");
                    setDownloadingState(false);
                    appendLog("❌ " + error);
                });
            }

            @Override
            public void onMerging() {
                SwingUtilities.invokeLater(() -> {
                    statusLabel.setText("状态: 合并文件中...");
                    appendLog("正在合并分段文件...");
                });
            }

            @Override
            public void onSingleThreadMode(String reason) {
                SwingUtilities.invokeLater(() -> {
                    appendLog("⚠ " + reason + "，切换至单线程模式");
                });
            }

            @Override
            public void onModeSwitch(String fromMode, String toMode, String reason) {
                SwingUtilities.invokeLater(() -> {
                    appendLog("🔄 [回退] " + fromMode + " ➜ " + toMode);
                    appendLog("  原因: " + reason);
                });
            }
        });

        // 在后台线程启动下载
        isDownloading = true;
        setDownloadingState(true);
        progressBar.setValue(0);
        progressBar.setString(i18n("connecting"));
        statusLabel.setText("状态: 连接中...");
        speedLabel.setText("速度: --");
        etaLabel.setText("剩余: --");
        sizeLabel.setText("大小: --");

        downloadThread = new Thread(() -> {
            try {
                downloader.start();
            } catch (IOException e) {
                SwingUtilities.invokeLater(() -> {
                    statusLabel.setText("状态: 错误 ✗");
                    setDownloadingState(false);
                    appendLog("❌ 下载失败: " + e.getMessage());
                });
            }
        }, "Download-Worker");
        downloadThread.setDaemon(true);
        downloadThread.start();
    }

    private void togglePause() {
        if (downloader == null) return;
        if (downloader.isPaused()) {
            downloader.resume();
            pauseButton.setText("暂停");
            statusLabel.setText("状态: 下载中");
            appendLog("▶ 下载已恢复");
        } else {
            downloader.pause();
            pauseButton.setText("继续");
            statusLabel.setText("状态: 已暂停");
            appendLog("⏸ 下载已暂停");
        }
    }

    private void cancelDownload() {
        if (downloader == null) return;
        downloader.cancel();
        statusLabel.setText("状态: 已取消");
        progressBar.setString(i18n("cancelled"));
        setDownloadingState(false);
        appendLog("⏹ 下载已取消");
    }

    private void setDownloadingState(boolean downloading) {
        isDownloading = downloading;
        startButton.setEnabled(!downloading);
        pauseButton.setEnabled(downloading);
        cancelButton.setEnabled(downloading);
        urlField.setEnabled(!downloading);
        savePathField.setEnabled(!downloading);
        browseButton.setEnabled(!downloading);
        crawlButton.setEnabled(!downloading);
        threadCombo.setEnabled(!downloading);
        userAgentField.setEnabled(!downloading);
        customHeadersArea.setEnabled(!downloading);
        cookieField.setEnabled(!downloading);
        maxSegmentCombo.setEnabled(!downloading);
        proxyEnabledCheck.setEnabled(!downloading);
        aggressiveCheck.setEnabled(!downloading);
        speedTestButton.setEnabled(!downloading);
        importCookieButton.setEnabled(!downloading);
        addToQueueButton.setEnabled(!downloading);
        startQueueButton.setEnabled(!downloading);
        if (!downloading) {
            toggleProxyFields();
            toggleAggressiveFields();
            pauseButton.setText("暂停");
            segmentTableModel.setRowCount(0);
        } else {
            proxyTypeCombo.setEnabled(false);
            proxyHostField.setEnabled(false);
            proxyPortSpinner.setEnabled(false);
            proxyUserField.setEnabled(false);
            proxyPasswordField.setEnabled(false);
            ipPoolArea.setEnabled(false);
            testProxyButton.setEnabled(false);
        }
    }

    // ================== 工具方法 ==================

    private void appendLog(String level, String message) {
        String time = new java.text.SimpleDateFormat("HH:mm:ss").format(new Date());
        String fullLine = "[" + time + " " + level + "] " + message;
        
        // 存储到列表（用于筛选）
        synchronized (logEntries) {
            logEntries.add(new String[]{level, message, fullLine});
        }
        
        // 根据当前筛选级别决定是否显示
        String selectedLevel = (String) logLevelFilter.getSelectedItem();
        if ("全部".equals(selectedLevel) || level.equals(selectedLevel)) {
            logArea.append(fullLine + "\n");
            logArea.setCaretPosition(logArea.getDocument().getLength());
        }
    }

    private void appendLog(String message) {
        appendLog("INFO", message);
    }

    /** 
     * 按日志级别重新渲染日志区域
     * 当用户切换筛选级别时调用
     */
    private void renderFilteredLogs() {
        String selectedLevel = (String) logLevelFilter.getSelectedItem();
        logArea.setText("");
        synchronized (logEntries) {
            for (String[] entry : logEntries) {
                String level = entry[0];
                String fullLine = entry[2];
                if ("全部".equals(selectedLevel) || level.equals(selectedLevel)) {
                    logArea.append(fullLine + "\n");
                }
            }
        }
        logArea.setCaretPosition(logArea.getDocument().getLength());
    }

    private Map<String, String> parseCustomHeaders() {
        Map<String, String> headers = new LinkedHashMap<>();
        String text = customHeadersArea.getText().trim();
        if (text.isEmpty()) return headers;

        String[] lines = text.split("\n");
        for (String line : lines) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            int colonIdx = line.indexOf(':');
            if (colonIdx > 0) {
                String key = line.substring(0, colonIdx).trim();
                String value = line.substring(colonIdx + 1).trim();
                if (!key.isEmpty()) {
                    headers.put(key, value);
                }
            }
        }
        return headers;
    }

    private String extractFileName(String url) {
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

    private String formatTimeDisplay(long millis) {
        long totalSecs = millis / 1000;
        if (totalSecs < 60) return totalSecs + "秒";
        long mins = totalSecs / 60;
        long secs = totalSecs % 60;
        if (mins < 60) return mins + "分" + secs + "秒";
        long hours = mins / 60;
        mins %= 60;
        return hours + "时" + mins + "分" + secs + "秒";
    }

    private long parseSizeLimit(String str) {
        if (str == null || "不限制".equals(str)) return 0;
        try {
            str = str.trim().toUpperCase();
            long multiplier = 1;
            if (str.endsWith("GB")) { multiplier = 1024L * 1024 * 1024; str = str.replace("GB", "").trim(); }
            else if (str.endsWith("MB")) { multiplier = 1024 * 1024; str = str.replace("MB", "").trim(); }
            else if (str.endsWith("KB")) { multiplier = 1024; str = str.replace("KB", "").trim(); }
            else if (str.endsWith("B")) { str = str.replace("B", "").trim(); }
            double val = Double.parseDouble(str);
            return (long)(val * multiplier);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** 爬取网站可下载资源 */
    private void crawlWebsite() {
        String pageUrl = urlField.getText().trim();
        if (pageUrl.isEmpty()) {
            JOptionPane.showMessageDialog(this, "请先在下载地址输入框中输入网页 URL", "提示", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        // 在后台线程执行爬取
        JDialog progressDialog = new JDialog(this, "正在爬取...", true);
        progressDialog.setSize(300, 80);
        progressDialog.setLocationRelativeTo(this);
        JLabel progressLabel = new JLabel("正在解析网页，提取下载链接...", SwingConstants.CENTER);
        progressDialog.add(progressLabel);

        new Thread(() -> {
            try {
                String cookie = cookieField.getText().trim();
                if (cookie.isEmpty()) cookie = null;
                List<MultiThreadDownloader.FoundResource> resources = MultiThreadDownloader.crawlWebsite(pageUrl, cookie);
                SwingUtilities.invokeLater(() -> {
                    progressDialog.dispose();
                    if (resources.isEmpty()) {
                        JOptionPane.showMessageDialog(this, "未找到可下载的资源链接", "爬取结果", JOptionPane.INFORMATION_MESSAGE);
                    } else {
                        showCrawlResults(resources);
                    }
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    progressDialog.dispose();
                    JOptionPane.showMessageDialog(this, "爬取失败: " + ex.getMessage(), "错误", JOptionPane.ERROR_MESSAGE);
                    appendLog("❌ 爬取失败: " + ex.getMessage());
                });
            }
        }, "Crawl-Worker").start();

        progressDialog.setVisible(true);
    }

    private void showCrawlResults(List<MultiThreadDownloader.FoundResource> resources) {
        JDialog dialog = new JDialog(this, "爬取结果 - 共 " + resources.size() + " 个资源", true);
        dialog.setSize(800, 550);
        dialog.setLocationRelativeTo(this);

        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBorder(new EmptyBorder(10, 10, 10, 10));

        // 顶部工具栏：按类别筛选 + 全选
        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        toolbar.add(new JLabel("类型筛选:"));
        Set<String> categories = new LinkedHashSet<>();
        for (MultiThreadDownloader.FoundResource r : resources) categories.add(r.category);
        JComboBox<String> typeFilter = new JComboBox<>();
        typeFilter.addItem("全部 (" + resources.size() + ")");
        for (String cat : categories) {
            long count = resources.stream().filter(r -> r.category.equals(cat)).count();
            typeFilter.addItem(cat + " (" + count + ")");
        }
        toolbar.add(typeFilter);
        toolbar.add(Box.createHorizontalStrut(20));
        JButton selectAllBtn = new JButton("全选");
        toolbar.add(selectAllBtn);
        JButton deselectAllBtn = new JButton("反选");
        toolbar.add(deselectAllBtn);
        panel.add(toolbar, BorderLayout.NORTH);

        // 表头说明
        JLabel infoLabel = new JLabel("找到 " + resources.size() + " 个可下载资源，勾选后点击按钮添加到下载队列");
        panel.add(infoLabel, BorderLayout.SOUTH);

        // 表格（带复选框）
        String[] columns = {"选择", "文件名", "类型", "大小", "URL"};
        Object[][] data = new Object[resources.size()][5];
        final boolean[] selected = new boolean[resources.size()];
        for (int i = 0; i < resources.size(); i++) {
            MultiThreadDownloader.FoundResource r = resources.get(i);
            data[i][0] = Boolean.TRUE;
            selected[i] = true;
            data[i][1] = r.fileName;
            data[i][2] = r.shortType;
            data[i][3] = r.fileSize > 0 ? MultiThreadDownloader.formatFileSize(r.fileSize) : "未知";
            data[i][4] = r.url;
        }

        javax.swing.table.DefaultTableModel tableModel = new javax.swing.table.DefaultTableModel(data, columns) {
            @Override
            public Class<?> getColumnClass(int col) { return col == 0 ? Boolean.class : String.class; }
            @Override
            public boolean isCellEditable(int row, int col) { return col == 0; }
        };

        JTable table = new JTable(tableModel);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
        table.getColumnModel().getColumn(0).setPreferredWidth(40);
        table.getColumnModel().getColumn(0).setMaxWidth(50);
        table.getColumnModel().getColumn(1).setPreferredWidth(150);
        table.getColumnModel().getColumn(2).setPreferredWidth(80);
        table.getColumnModel().getColumn(3).setPreferredWidth(80);
        table.getColumnModel().getColumn(4).setPreferredWidth(400);

        // 复选框变化监听
        tableModel.addTableModelListener(e -> {
            int row = e.getFirstRow();
            int col = e.getColumn();
            if (col == 0 && row >= 0 && row < selected.length) {
                selected[row] = Boolean.TRUE.equals(tableModel.getValueAt(row, 0));
            }
        });

        // 全选/反选
        selectAllBtn.addActionListener(e -> {
            for (int i = 0; i < selected.length; i++) {
                selected[i] = true;
                tableModel.setValueAt(Boolean.TRUE, i, 0);
            }
        });
        deselectAllBtn.addActionListener(e -> {
            for (int i = 0; i < selected.length; i++) {
                selected[i] = false;
                tableModel.setValueAt(Boolean.FALSE, i, 0);
            }
        });

        // 类型筛选
        typeFilter.addActionListener(e -> {
            String filterStr = (String) typeFilter.getSelectedItem();
            if (filterStr == null) return;
            String filterType = filterStr.startsWith("全部") ? null : filterStr.substring(0, filterStr.indexOf(" ("));
            tableModel.setRowCount(0);
            for (int i = 0; i < resources.size(); i++) {
                MultiThreadDownloader.FoundResource r = resources.get(i);
                if (filterType == null || r.category.equals(filterType)) {
                    tableModel.addRow(new Object[]{selected[i], r.fileName, r.shortType,
                            r.fileSize > 0 ? MultiThreadDownloader.formatFileSize(r.fileSize) : "未知", r.url});
                }
            }
        });

        JScrollPane scroll = new JScrollPane(table);
        panel.add(scroll, BorderLayout.CENTER);

        // 按钮
        JPanel btnPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton singleSelectButton = new JButton("📥 使用选中链接");
        singleSelectButton.addActionListener(e -> {
            int row = table.getSelectedRow();
            if (row >= 0) {
                String selectedUrl = (String) table.getValueAt(row, 4);
                String fileName = (String) table.getValueAt(row, 1);
                urlField.setText(selectedUrl);
                String parentDir = savePathField.getText().trim();
                if (!parentDir.isEmpty()) {
                    File pf = new File(parentDir);
                    parentDir = pf.getParent() != null ? pf.getParent() : ".";
                }
                savePathField.setText(new File(parentDir, fileName).getAbsolutePath());
                appendLog("🔗 已选择爬取链接: " + fileName);
                dialog.dispose();
            }
        });
        btnPanel.add(singleSelectButton);

        JButton batchAddButton = new JButton("📋 批量添加到队列");
        batchAddButton.addActionListener(e -> {
            int added = 0;
            String parentDir = savePathField.getText().trim();
            if (!parentDir.isEmpty()) {
                File pf = new File(parentDir);
                parentDir = pf.getParent() != null ? pf.getParent() : ".";
            } else {
                parentDir = ".";
            }
            for (int i = 0; i < resources.size(); i++) {
                if (selected[i]) {
                    MultiThreadDownloader.FoundResource r = resources.get(i);
                    String saveP = new File(parentDir, r.fileName).getAbsolutePath();
                    String entry = saveP + " | " + r.url;
                    if (!queueListModel.contains(entry)) {
                        queueListModel.addElement(entry);
                        added++;
                    }
                }
            }
            appendLog("📋 已添加 " + added + " 个链接到下载队列");
            dialog.dispose();
        });
        btnPanel.add(batchAddButton);

        JButton closeButton = new JButton("关闭");
        closeButton.addActionListener(e -> dialog.dispose());
        btnPanel.add(closeButton);
        panel.add(btnPanel, BorderLayout.SOUTH);

        dialog.setContentPane(panel);
        dialog.setVisible(true);
    }

    // ================== 下载队列操作 ==================

    private void addCurrentToQueue() {
        String url = urlField.getText().trim();
        if (url.isEmpty()) {
            JOptionPane.showMessageDialog(this, "请先输入下载地址", "提示", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String savePath = savePathField.getText().trim();
        if (savePath.isEmpty()) savePath = extractFileName(url);
        String entry = savePath + " | " + url;
        if (!queueListModel.contains(entry)) {
            queueListModel.addElement(entry);
            appendLog("队列: 已添加 " + savePath);
        }
    }

    private void startQueueDownload() {
        if (queueListModel.isEmpty()) {
            JOptionPane.showMessageDialog(this, "队列为空，请先添加下载任务", "提示", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        int threadCount = (Integer) threadCombo.getSelectedItem();
        Map<String, String> headers = parseCustomHeaders();
        String cookie = cookieField.getText().trim();
        boolean aggressive = aggressiveCheck.isSelected();

        Proxy proxy = null;
        String proxyUser = null;
        String proxyPass = null;
        if (proxyEnabledCheck.isSelected()) {
            String host = proxyHostField.getText().trim();
            int port = (int) proxyPortSpinner.getValue();
            proxyUser = proxyUserField.getText().trim();
            proxyPass = new String(proxyPasswordField.getPassword());
            Proxy.Type type = "SOCKS".equals(proxyTypeCombo.getSelectedItem()) ? java.net.Proxy.Type.SOCKS : java.net.Proxy.Type.HTTP;
            proxy = new java.net.Proxy(type, new java.net.InetSocketAddress(host, port));
        }

        List<MultiThreadDownloader.ProxyInfo> pool = new ArrayList<>();
        if (aggressive && !ipPoolArea.getText().trim().isEmpty()) {
            String[] lines = ipPoolArea.getText().trim().split("\\n");
            for (String line : lines) {
                line = line.trim();
                if (line.isEmpty()) continue;
                String[] parts = line.split(":");
                try {
                    if (parts.length >= 2) {
                        pool.add(new MultiThreadDownloader.ProxyInfo(parts[0].trim(),
                                Integer.parseInt(parts[1].trim()),
                                parts.length >= 3 && "SOCKS".equalsIgnoreCase(parts[0]) ? java.net.Proxy.Type.SOCKS : java.net.Proxy.Type.HTTP));
                    }
                } catch (NumberFormatException ignored) {}
            }
        }

        MultiThreadDownloader.DownloadQueue queue = new MultiThreadDownloader.DownloadQueue(
                threadCount, userAgentField.getText().trim(), headers, cookie.isEmpty() ? null : cookie,
                proxy, proxyUser, proxyPass, aggressive, pool);

        // Parse items from list
        for (int i = 0; i < queueListModel.size(); i++) {
            String entry = queueListModel.elementAt(i);
            int sepIdx = entry.indexOf(" | ");
            if (sepIdx > 0) {
                String path = entry.substring(0, sepIdx).trim();
                String url = entry.substring(sepIdx + 3).trim();
                queue.addItem(url, path);
            }
        }

        queue.setListener(new MultiThreadDownloader.DownloadListener() {
            @Override
            public void onLog(String msg) {
                SwingUtilities.invokeLater(() -> appendLog("INFO", msg));
            }
            @Override
            public void onLog(MultiThreadDownloader.LogLevel level, String msg) {
                SwingUtilities.invokeLater(() -> appendLog(level.name(), msg));
            }
            @Override
            public void onQueueNext(int index, int total, String url, String fileName) {
                SwingUtilities.invokeLater(() -> {
                    statusLabel.setText("状态: 队列 [" + (index + 1) + "/" + total + "]");
                    progressBar.setValue(0);
                    progressBar.setString(i18n("queueProgress"));
                });
            }
        });

        setDownloadingState(true);
        new Thread(() -> {
            try {
                queue.start();
            } finally {
                SwingUtilities.invokeLater(() -> {
                    setDownloadingState(false);
                    statusLabel.setText("状态: 队列完成");
                });
            }
        }, "Queue-Worker").start();
    }

    // ================== 代理测试 ==================

    private void testCurrentProxy() {
        String host = proxyHostField.getText().trim();
        int port = (int) proxyPortSpinner.getValue();
        if (host.isEmpty()) {
            JOptionPane.showMessageDialog(this, "请先输入代理地址", "提示", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        Proxy.Type type = "SOCKS".equals(proxyTypeCombo.getSelectedItem()) ? java.net.Proxy.Type.SOCKS : java.net.Proxy.Type.HTTP;
        MultiThreadDownloader.ProxyInfo pi = new MultiThreadDownloader.ProxyInfo(host, port, type);

        appendLog("INFO", "正在测试代理: " + host + ":" + port);
        new Thread(() -> {
            MultiThreadDownloader.ProxyTestResult result = MultiThreadDownloader.testProxy(pi);
            SwingUtilities.invokeLater(() -> {
                if (result.reachable) {
                    appendLog("INFO", "✅ 代理可用: " + result.toString());
                    JOptionPane.showMessageDialog(this, "代理可用！\n延迟: " + result.latencyMs + "ms", "测试结果", JOptionPane.INFORMATION_MESSAGE);
                } else {
                    appendLog("WARN", "❌ 代理不可用: " + result.toString());
                    JOptionPane.showMessageDialog(this, "代理不可达！\n" + (result.error != null ? result.error : "连接超时"), "测试结果", JOptionPane.WARNING_MESSAGE);
                }
            });
        }, "ProxyTest-Worker").start();
    }

    // ================== 测速 ==================

    private void runSpeedTest() {
        String url = urlField.getText().trim();
        if (url.isEmpty()) {
            JOptionPane.showMessageDialog(this, "请先输入下载地址", "提示", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        speedTestButton.setEnabled(false);
        speedTestButton.setText("⏳ 测速中...");
        appendLog("INFO", "⚡ 正在测试连接速度...");

        new Thread(() -> {
            try {
                MultiThreadDownloader tester = new MultiThreadDownloader(url, "", 1);
                tester.setUserAgent(userAgentField.getText().trim());
                if (proxyEnabledCheck.isSelected()) {
                    String host = proxyHostField.getText().trim();
                    int port = (int) proxyPortSpinner.getValue();
                    String user = proxyUserField.getText().trim();
                    String pass = new String(proxyPasswordField.getPassword());
                    tester.setProxy(host, port, user, pass);
                }
                MultiThreadDownloader.ConnectionQuality cq = tester.testConnectionQuality(url);

                SwingUtilities.invokeLater(() -> {
                    speedTestButton.setEnabled(true);
                    speedTestButton.setText("⚡ 测速");
                    if (cq.speedBps > 0) {
                        String msg = "测速结果:\n" +
                                "  延迟: " + cq.latency + "\n" +
                                "  速度: " + MultiThreadDownloader.formatFileSize(cq.speedBps) + "/s\n" +
                                "  文件大小: " + (cq.fileSize > 0 ? MultiThreadDownloader.formatFileSize(cq.fileSize) : "未知") + "\n" +
                                "  推荐线程数: " + cq.recommendedThreads;
                        appendLog("INFO", msg.replace("\n", " | "));
                        int choice = JOptionPane.showConfirmDialog(this, msg + "\n\n是否使用推荐线程数?",
                                "测速结果", JOptionPane.YES_NO_OPTION, JOptionPane.INFORMATION_MESSAGE);
                        if (choice == JOptionPane.YES_OPTION) {
                            threadCombo.setSelectedItem(cq.recommendedThreads);
                        }
                    } else {
                        appendLog("WARN", "测速失败，请检查网络连接");
                    }
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    speedTestButton.setEnabled(true);
                    speedTestButton.setText("⚡ 测速");
                    appendLog("ERROR", "测速异常: " + ex.getMessage());
                });
            }
        }, "SpeedTest-Worker").start();
    }

    // ================== Cookie 导入 ==================

    private void importBrowserCookies() {
        java.util.List<String> profiles = MultiThreadDownloader.BrowserCookieReader.findBrowserProfiles();
        if (profiles.isEmpty()) {
            JOptionPane.showMessageDialog(this,
                    "未找到浏览器配置文件。\n\n支持: Chrome / Edge / Firefox\n" +
                    "如果已安装浏览器但未检测到，请手动输入 Cookie。",
                    "未找到浏览器", JOptionPane.WARNING_MESSAGE);
            return;
        }

        JDialog dialog = new JDialog(this, "导入浏览器 Cookie", true);
        dialog.setSize(600, 400);
        dialog.setLocationRelativeTo(this);

        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBorder(new EmptyBorder(10, 10, 10, 10));

        panel.add(new JLabel("选择浏览器配置文件:"), BorderLayout.NORTH);

        DefaultListModel<String> model = new DefaultListModel<>();
        for (String p : profiles) model.addElement(p);
        JList<String> list = new JList<>(model);
        panel.add(new JScrollPane(list), BorderLayout.CENTER);

        // Domain filter
        JPanel bottomPanel = new JPanel(new BorderLayout(4, 4));
        JPanel filterPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        filterPanel.add(new JLabel("域名过滤 (可选):"));
        JTextField domainField = new JTextField(20);
        filterPanel.add(domainField);
        bottomPanel.add(filterPanel, BorderLayout.NORTH);

        JPanel btnPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton importButton = new JButton("导入");
        importButton.addActionListener(e -> {
            int idx = list.getSelectedIndex();
            if (idx < 0) {
                JOptionPane.showMessageDialog(dialog, "请选择一个配置文件", "提示", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            String selected = profiles.get(idx);
            String domain = domainField.getText().trim();
            dialog.dispose();
            doImportCookies(selected, domain.isEmpty() ? null : domain);
        });
        btnPanel.add(importButton);
        JButton cancelButton = new JButton("取消");
        cancelButton.addActionListener(e -> dialog.dispose());
        btnPanel.add(cancelButton);
        bottomPanel.add(btnPanel, BorderLayout.SOUTH);

        panel.add(bottomPanel, BorderLayout.SOUTH);
        dialog.setContentPane(panel);
        dialog.setVisible(true);
    }

    private void doImportCookies(String profilePath, String domainFilter) {
        new Thread(() -> {
            try {
                java.util.List<MultiThreadDownloader.BrowserCookie> cookies;
                if (profilePath.contains("Firefox")) {
                    String dbPath = profilePath.substring(profilePath.indexOf(":") + 1);
                    cookies = MultiThreadDownloader.BrowserCookieReader.importFirefoxCookies(dbPath, domainFilter);
                } else {
                    String dbPath = profilePath.substring(profilePath.indexOf(":") + 1);
                    cookies = MultiThreadDownloader.BrowserCookieReader.importChromeCookies(dbPath, domainFilter);
                }

                SwingUtilities.invokeLater(() -> {
                    if (cookies.isEmpty()) {
                        appendLog("WARN", "未找到匹配的 Cookie");
                        JOptionPane.showMessageDialog(this, "未找到匹配的 Cookie", "导入结果", JOptionPane.INFORMATION_MESSAGE);
                    } else {
                        StringBuilder sb = new StringBuilder();
                        for (MultiThreadDownloader.BrowserCookie ck : cookies) {
                            if (sb.length() > 0) sb.append("; ");
                            sb.append(ck.name).append("=").append(ck.value);
                        }
                        cookieField.setText(sb.toString());
                        appendLog("INFO", "✅ 成功导入 " + cookies.size() + " 个 Cookie");
                        JOptionPane.showMessageDialog(this, "成功导入 " + cookies.size() + " 个 Cookie", "导入成功", JOptionPane.INFORMATION_MESSAGE);
                    }
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    appendLog("ERROR", "Cookie 导入失败: " + ex.getMessage());
                    JOptionPane.showMessageDialog(this, "导入失败: " + ex.getMessage(), "错误", JOptionPane.ERROR_MESSAGE);
                });
            }
        }, "CookieImport-Worker").start();
    }

    // ================== 日志过滤与导出 ==================

    private void filterLogByLevel() {
        renderFilteredLogs();
    }

    private void exportDiagnostics() {
        if (downloader == null) {
            JOptionPane.showMessageDialog(this, "请先开始下载", "提示", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        new Thread(() -> {
            try {
                File diagFile = downloader.exportDiagnostics();
                SwingUtilities.invokeLater(() -> {
                    appendLog("INFO", "📦 诊断包已导出: " + diagFile.getAbsolutePath());
                    JOptionPane.showMessageDialog(this, "诊断包已导出到:\n" + diagFile.getAbsolutePath(), "导出成功", JOptionPane.INFORMATION_MESSAGE);
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    appendLog("ERROR", "导出失败: " + ex.getMessage());
                });
            }
        }, "DiagExport-Worker").start();
    }

    // ================== 分段状态更新 ==================

    /** 更新分段状态表格 */
    private void updateSegmentTable() {
        if (downloader == null) return;
        java.util.List<MultiThreadDownloader.SegmentStatus> statuses = downloader.getSegmentStatuses();
        SwingUtilities.invokeLater(() -> {
            segmentTableModel.setRowCount(0);
            for (MultiThreadDownloader.SegmentStatus ss : statuses) {
                String statusIcon;
                switch (ss.status) {
                    case "完成": statusIcon = "🟢"; break;
                    case "下载中": statusIcon = "🔵"; break;
                    case "连接中": statusIcon = "🟡"; break;
                    case "重试中": statusIcon = "🟠"; break;
                    case "失败": statusIcon = "🔴"; break;
                    case "403-提权中": statusIcon = "🟣"; break;  // 紫色表示提权中
                    case "跳过": statusIcon = "⚪"; break;
                    default: statusIcon = "⚪";
                }
                segmentTableModel.addRow(new Object[]{
                    "#" + (ss.segmentId + 1),
                    statusIcon + " " + ss.status,
                    MultiThreadDownloader.formatFileSize(ss.downloadedBytes),
                    MultiThreadDownloader.formatFileSize(ss.totalBytes),
                    MultiThreadDownloader.formatFileSize(ss.lastSpeed) + "/s",
                    ss.retryCount
                });
            }
        });
    }

    // ================== 语言切换 ==================

    private void switchLanguage() {
        String selected = (String) languageCombo.getSelectedItem();
        currentLang = "中文".equals(selected) ? "zh" : "en";
        setTitle(i18n("title"));
        // 动态更新所有注册的国际化组件
        applyI18n();
        appendLog("INFO", "语言已切换为: " + ("zh".equals(currentLang) ? "中文" : "English"));
    }

    // ================== 入口 ==================

    public static void main(String[] args) {
        // 设置系统外观
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {}

        SwingUtilities.invokeLater(() -> {
            DownloaderGUI gui = new DownloaderGUI();
            gui.setVisible(true);
        });
    }
}
