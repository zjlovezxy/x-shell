# X Shell — 把 X (Twitter) 网页版打包成安卓客户端

基于 **Capacitor 8** 的 WebView 壳,加载 `https://x.com` 移动端网页,内置双层去广告,
通过 GitHub Actions 自动打包 APK。

## 功能

- **壳**:WebView 加载 x.com,登录态存在 WebView Cookie 中,后续打开不用重登
- **双层去广告**:
  - 网络层:`MainActivity.shouldInterceptRequest` 拦截 `custom/adblock_hosts.txt`
    里的广告/追踪域名(请求根本不发出)
  - UI 层:注入 JS,移除时间线里的 **Promoted / 推广 / 广告 / Sponsored** 帖子
    (以 `data-testid="placementTracking"` 为标记,MutationObserver 持续扫描)
- **链接处理**:x.com / twitter.com / t.co 留在壳内,外部链接跳系统浏览器
- **CI**:push 到 main 自动出 debug APK;打 `v*` tag 额外出 release APK 并发到 GitHub Releases

## 使用

### GitHub Actions 打包(推荐)

1. push 到 `main` → Actions 自动构建 → 在 Artifacts 下载 `x-shell-debug`
2. 发版:打 tag `git tag v1.0.0 && git push --tags` → Release 页面自动挂 APK

### 本地打包(需 JDK 21 + Android SDK)

```bash
npm install
npx cap add android
cp custom/MainActivity.java android/app/src/main/java/com/example/xshell/MainActivity.java
cp custom/adblock_hosts.txt android/app/src/main/assets/adblock_hosts.txt
npx cap sync android
cd android && ./gradlew assembleDebug
# 产物: android/app/build/outputs/apk/debug/app-debug.apk
```

> android/ 目录由 CI/本地 `npx cap add android` 生成,不提交仓库。

## 自定义去广告

| 想改什么 | 改哪里 |
|---|---|
| 拦截/放行域名 | `custom/adblock_hosts.txt`(每行一个域名,含其子域名) |
| 隐藏规则(元素级) | `custom/MainActivity.java` 里的 `ADBLOCK_JS` 字符串 |
| App 名称/包名 | `capacitor.config.json` 的 `appName` / `appId` |

改完推送到仓库即可,Actions 会重新打包。

## 仓库结构

```
capacitor.config.json          # appId/appName/server.url=https://x.com
package.json                   # Capacitor 8 依赖
www/index.html                 # webDir 占位(壳实际加载 x.com)
custom/MainActivity.java       # 去广告 WebViewClient,CI 时覆盖生成的同名文件
custom/adblock_hosts.txt       # 域名黑名单,CI 时拷入 assets
.github/workflows/android.yml  # CI 打包
```

## 注意

- 未登录时 WebView 显示 X 的登录页,可在壳内直接登录
- release APK 未签名(无签名无法安装),需自行用 `apksigner` 签名
- UI 层去广告是 CSS/JS 隐藏,如果 X 改版导致选择器失效,更新 `ADBLOCK_JS` 即可
