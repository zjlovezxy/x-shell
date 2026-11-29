package com.example.xshell;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import com.getcapacitor.BridgeActivity;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/**
 * WebView 壳加载 x.com,双层去广告:
 *  1. 网络层:shouldInterceptRequest 拦截 adblock_hosts.txt 中的广告/追踪域名(请求根本不发出)
 *  2. UI 层:注入 JS 隐藏时间线里的 Promoted(推广)帖子 + 注入 CSS
 */
public class MainActivity extends BridgeActivity {

    private Set<String> blockHosts = new HashSet<>();

    // JS:MutationObserver 移除含 placementTracking(推广帖标记)或 "Promoted/广告" 字样的推文
    private static final String ADBLOCK_JS =
        "(function(){" +
        "var CSS='[data-testid=\"placementTracking\"]{display:none!important}'" +
        "+',div[data-testid=\"cellInnerDiv\"]:has([data-testid=\"placementTracking\"]){display:none!important}';" +
        "var st=document.createElement('style');st.textContent=CSS;document.documentElement.appendChild(st);" +
        "var kill=function(el){" +
        " var cell=el.closest('div[data-testid=\"cellInnerDiv\"]')||el.closest('article');" +
        " if(cell){cell.style.display='none';cell.setAttribute('data-adblock-hidden','1');return true;}" +
        " el.style.display='none';return true;};" +
        "var sweep=function(){" +
        " document.querySelectorAll('[data-testid=\"placementTracking\"]').forEach(kill);" +
        " document.querySelectorAll('span[data-testid=\"app-text-transition-container\"]').forEach(function(s){" +
        "  var t=s.textContent||'';" +
        "  if(/^(Promoted|推广|广告|Sponsored)$/.test(t.trim())){kill(s);}" +
        " });};" +
        "var mo=new MutationObserver(function(){sweep();});" +
        "function start(){" +
        " sweep();" +
        " mo.observe(document.body,{childList:true,subtree:true});" +
        "}" +
        "if(document.body){start();}" +
        "else{document.addEventListener('DOMContentLoaded',start);}" +
        "})();";

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        loadBlockHosts();

        WebView webView = this.bridge.getWebView();
        webView.setWebViewClient(new AdBlockClient());
    }

    private void loadBlockHosts() {
        try {
            InputStream is = getAssets().open("adblock_hosts.txt");
            BufferedReader r = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                blockHosts.add(line.toLowerCase());
            }
            r.close();
        } catch (Exception e) {
            // 清单缺失则仅启用 JS 层去广告
        }
    }

    private class AdBlockClient extends WebViewClient {

        // ---- 网络层拦截:广告/追踪域名直接返回空响应 ----
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            if (!blockHosts.isEmpty()) {
                Uri url = request.getUrl();
                String host = url.getHost() == null ? "" : url.getHost().toLowerCase();
                if (isBlocked(host)) {
                    return new WebResourceResponse("text/plain", "utf-8",
                            new ByteArrayInputStream(new byte[0]));
                }
            }
            return super.shouldInterceptRequest(view, request);
        }

        private boolean isBlocked(String host) {
            for (String b : blockHosts) {
                if (host.equals(b) || host.endsWith("." + b)) return true;
            }
            return false;
        }

        // ---- 链接处理:X 域内留在壳里,外部链接跳系统浏览器 ----
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            Uri url = request.getUrl();
            String scheme = url.getScheme() == null ? "" : url.getScheme();
            if (scheme.equals("intent")) {
                try {
                    Intent i = Intent.parseUri(url.toString(), Intent.URI_INTENT_SCHEME);
                    startActivity(i);
                } catch (Exception ignored) {}
                return true;
            }
            if (scheme.equals("mailto") || scheme.equals("tel")) return false;
            String host = url.getHost() == null ? "" : url.getHost().toLowerCase();
            boolean inApp = host.equals("x.com") || host.endsWith(".x.com")
                    || host.equals("twitter.com") || host.endsWith(".twitter.com")
                    || host.equals("t.co") || host.endsWith(".t.co")
                    || host.equals("x-shell.local");
            if (!inApp) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, url));
                } catch (Exception ignored) {}
                return true;
            }
            return false;
        }

        // ---- 注入:页面开始时先注入 JS 脚本,尽早生效 ----
        @Override
        public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
            super.onPageStarted(view, url, favicon);
            view.evaluateJavascript(ADBLOCK_JS, null);
        }
    }
}
