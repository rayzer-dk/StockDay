# StockDay Android 0.2.1

- Scrollable widget stock list; no fixed ten-row cap.
- Direct settings button for launchers without widget reconfiguration support.
- Compact historical price graphs, with a directional fallback.
- Unit tests, lint, APK verification, and Android 35/36 runtime smoke tests are required before publication. Android 37 runtime coverage is explicitly reported as unavailable when its system image is missing.
- APK is debug-signed; update installation requires the same signing certificate as the installed app. Export data before uninstalling any incompatible build.
