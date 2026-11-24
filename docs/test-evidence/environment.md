# Test environment (Milestone 5, Phase T2)

| Item | Value |
|---|---|
| Execution date | 2026-11-24 |
| Execution times (UTC) | Maven 17:46:17–17:46:43 · Node 17:46:54 · browser suites 17:47:01–17:51:41 |
| Executed by | Claude Code (automated runs in a Linux cloud container); no human tester |
| Operating system | Ubuntu 24.04.5 LTS, Linux 6.18.44 x86_64, 4 CPUs, 15 GB RAM |
| Java | OpenJDK 21.0.13.1 (Ubuntu build 21.0.13.1+2-1-24.04.1) |
| Maven | Apache Maven 3.9.11 |
| Node.js | v22.23.5 (built-in `node:test` runner; no npm packages) |
| Browser | Chromium 158.0.8127.36, driven by Playwright 1.63.0 (headless). Desktop 1280×900, tablet 768×1024 and iPhone 13 emulation (390×664 viewport at 3× device pixel ratio, touch) |
| Git | branch `phase-3-frontend`, baseline commit `79b330b`. Application code (`src/main`, `pom.xml`) is identical to `79b330b`; T2 added only test files, a test-runner suite list and documentation |
| Application under test | The packaged Spring Boot jar `target/musecafe-prototype-0.1.0-SNAPSHOT.jar`, built from the commit above |
| Database (Java tests) | Private in-memory H2 databases (and file databases under `target/` for the restart tests), set by `src/test/resources/config/application.properties`; sample menu data disabled |
| Database (browser tests) | Throwaway H2 file databases, deleted and recreated for each run: `target/browser-tests/musecafe` (AUTO_SERVER mode, port 18080), and `target/browser-tests-lifecycle/musecafe` (port 18081, started and stopped by the lifecycle suite). Development sample menu loaded (13 items, 12 orderable) |
| Development database | `data/musecafedb.mv.db` was not used. Its SHA-256 checksum, size (32 768 bytes) and modification time (2026-11-24 00:04:20) were unchanged after all runs |
| Payment processor | Simulated (`StubCardPaymentProcessor`): `tok_visa` approved, `tok_decline` declined, `tok_error` no answer. No real payment service and no card numbers |
