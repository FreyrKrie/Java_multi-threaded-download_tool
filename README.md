Multi-threaded Java Download Tool  
A Java-based multi-threaded download tool (with graphical interface), designed for download scenarios that require high concurrency, resumable downloads, proxy support, and anti-detection capabilities. The project focuses on an easy-to-use GUI, offering multi-threaded segmented downloads, breakpoint resume, proxy pool / aggressive mode, browser cookie import, batch queue downloads, diagnostic export, and other practical features.

The current implementation is a desktop Java application (Swing GUI), with ongoing improvements and additional features and stability enhancements planned.

Key Features  
- Multi-threaded segmented downloads (adjustable thread count)  
- Resume interrupted downloads and segment merging  
- Graphical interface (supports Chinese/English language switching)  
- Custom request headers and User-Agent  
- Browser cookie import (supports Chrome / Firefox)  
- Supports HTTP/HTTPS proxy and SOCKS proxy, with a proxy testing tool  
- Aggressive mode (random UA, IP proxy pool, and browser fingerprint spoofing) to improve robustness against anti-scraping / anti-blocking environments  
- Download queue (batch tasks) and queue state persistence  
- Speed test tool: automatically estimates recommended thread count  
- Log management and diagnostic package export (for troubleshooting)  
- Local lightweight persistence (config/ directory for saving settings, history, proxy pool, and resume state)

Code Structure (Brief)  
- `MultiThreadDownloader.java` — Core download logic (segmentation, retry, proxy, merging, queue, etc.)  
- `DownloaderGUI.java` — Swing GUI, handling user interaction, scraping, queue management, and UI callbacks  
- `DatabaseManager.java` — Lightweight persistence layer, saves settings, history, and resume state

Build & Run (Quick Start)  
First ensure JDK is installed (11+ recommended). Execute in the project root directory:

```
Compile
javac -d out project/*.java
Run (from compiled output)
java -cp out DownloaderGUI
(Optional) Package as executable JAR:
jar --create --file MultiThreadDownloader.jar -C out .
java -jar MultiThreadDownloader.jar
```

Note: If you use an IDE (IntelliJ IDEA, Eclipse, etc.), you can directly import the source code under `project/` into your project and run the `main` method of `DownloaderGUI`.

Configuration & Persistence  
The program creates a `config/` directory in the current working directory to store:

- `settings.properties` — User configuration  
- `download_history.txt` — Download history  
- `proxy_pool.txt` — Proxy pool list  
- `resume_state.txt` — Resume information for the current download  
- `queue_state.txt` — Download queue state  

You can edit `settings.properties` or modify settings in the GUI; the program automatically saves and loads these files.

Usage Tips  
- Default thread count: 4–8 recommended (adjust based on bandwidth and target server limits).  
- Aggressive mode: Suitable for scenarios that require bypassing simple anti-scraping measures, but may violate the target site's terms of use; use with caution.  
- Proxy pool: It is recommended to use only trusted proxies and periodically check proxy availability.  
- Cookie import: Importing browser cookies can be used to download restricted resources with logged-in sessions; ensure you have legal authorization to use these cookies.  

Logging & Diagnostics  
The GUI includes a built-in log viewer with level filtering and the ability to export a diagnostic package (ZIP) for locating faults (contains logs, configuration, and some runtime information).

Development & Contributing  
Issues and pull requests are welcome. Suggested workflow:

1. Fork the repository and create a feature branch.  
2. Submit clear commits and add necessary unit/integration tests (if applicable).  
3. Open a PR describing the changes and testing approach.  
4. Follow the existing source code style (single-file implementation, keeping synchronous control and error handling as simple and straightforward as possible).

TODO (Optional Directions)  
- Refactor core logic into multiple classes/packages for better maintainability  
- Add unit tests and integration tests  
- Support cross-platform packaging (native installers)  
- Provide a CLI mode for running in server environments without a GUI  
- Enhance automatic proxy pool detection and health checking strategies  

License  
MIT

Contact  
Author: FreyrKrie  
Repository: FreyrKrie/Java_multi-threaded-download_tool
