# 云听助手 · Cloud Listen Helper

Android 0.1.1 开发预览版，前台辅助，不修改网易云，不伪造广告观看或奖励记录。自动化可能违反活动规则，请先核对平台规则，仅在自己授权的设备和账号使用，不用于批量账号或虚假广告流量。

## 下载
构建成功后在 Actions 的 Android debug APK 工作流页面下载 APK artifact（ZIP，解压后安装 APK）。开发预览版，使用调试签名。

## 兼容性
Android 7+，本地中文 OCR 需要 Android 11+。不绑定手机品牌，不需要 Root、Shizuku 或网络权限。仅在亮屏时前台辅助。外部应用只检测包名，不读取或点击其内容；遇到未知界面或未确认奖励停止。Android 13+ 侧载安装的无障碍限制须按系统正常流程处理。

## 构建
JDK 17，Gradle 8.9，Android SDK 35。执行 `bash scripts/test.sh` 和 `gradle --no-daemon :app:assembleDebug`。

## 使用
启用无障碍服务，确认已安装网易云音乐且活动可用，初次仅执行 1 轮并观察实际结果，出现未知广告时手动处理。通过悬浮窗随时停止。

## 测试
纯 Java 状态机测试 130 项和人工标注回放/回归测试 69 项。逻辑回放不是实际 Android OCR、安装或真机测试。完整的真实奖励流程、各厂商兼容性仍需验证。
