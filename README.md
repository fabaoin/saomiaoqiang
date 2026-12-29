# Newland Android 8.1 离线扫码与体征录入 App

基于 Android 原生 Java 开发（`minSdk 26`、`targetSdk 27`、`compileSdk 34`），适配 Newland Android 8.1 手持扫码终端。

## 功能特性

- **Newland 扫描广播接收（默认值写死，支持设置页修改）**：
  - Action: `nlscan.action.SCANNER_RESULT`
  - 条码 1 Extra: `SCAN_BARCODE1`（优先读取）
  - 条码 2 Extra: `SCAN_BARCODE2`（为空时自动回退）
  - 码制类型 Extra: `SCAN_BARCODE_TYPE`
  - 码制类型名称 Extra: `SCAN_BARCODE_TYPE_NAME`
- **模拟键盘兜底**：主界面顶部保留直接填充兜底输入框，回车即可按相同规则解析测试。
- **7 字段表单**：
  - 扫码带出（支持手动修改）：`序号`、`姓名`、`性别`、`年龄`
  - 解析规则：按中英文逗号、制表符、竖线、中英文分号或空格拆分，依次填入前 4 项；不足 4 段时原串填入“序号”。
  - 手动体征（数字键盘，回车自动跳转）：`收缩压`、`舒张压`、`心率`
- **离线存储与导出**：
  - 保存并下一条：写入本地 SQLite（`newland_vitals.db`）并同步追加到 `exports/vital_records.csv`（UTF-8 BOM，Excel 打开不乱码），自动清空表单并将焦点退回扫码准备框。
  - 导出/分享 CSV：通过 `FileProvider` 调用系统分享面板导出 CSV。

## 真机联调步骤

1. 在 Newland 手持终端打开“扫描设置 / 扫描工具”：
   - 输出模式设置为 **API 广播模式**（不要选直接填充）。
   - 确认广播 Action 为 `nlscan.action.SCANNER_RESULT`。
   - 确认 Extra 参数为 `SCAN_BARCODE1` / `SCAN_BARCODE2` / `SCAN_BARCODE_TYPE` / `SCAN_BARCODE_TYPE_NAME`。
2. 如需通过 ADB 模拟广播测试：
   ```bash
   adb shell am broadcast -a nlscan.action.SCANNER_RESULT \
     --es SCAN_BARCODE1 "001,张三,男,65" \
     --ei SCAN_BARCODE_TYPE 1 \
     --es SCAN_BARCODE_TYPE_NAME "QR"
   ```
3. 如终端切回“直接填充”模式，可将光标停留在蓝色兜底输入框内扫码测试。

## GitHub Actions 云端自动打包

- 配置文件：`.github/workflows/build-apk.yml`
- 支持 push 到 `main` / `master` 分支自动触发，也支持在 GitHub Actions 页面点击 **Run workflow** 手动触发。
- 打包产物位于对应 workflow run 的 Artifacts：`newland-scan-debug-apk`（内含 `app-debug.apk`）。
