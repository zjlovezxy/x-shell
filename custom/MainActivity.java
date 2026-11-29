package com.example.xshell;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.activity.OnBackPressedCallback;

import com.getcapacitor.BridgeActivity;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/**
 * WebView 壳加载 x.com:
 *  1. 双层去广告(网络层域名拦截 + JS 隐藏 Promoted 帖子)
 *  2. 屏幕左/右边缘横滑 = 网页后退
 *  3. 物理返回键 = 网页后退,无可后退历史才退出
 *  4. 外部链接跳系统浏览器
 */
public class MainActivity extends BridgeActivity {

    private Set<String> blockHosts = new HashSet<>();
    private GestureDetector gestureDetector;
    private float edgePx;          // 边缘感应区宽度(px)
    private static final int EDGE_DP = 40;
    private static final int MIN_FLING_VX = 800;   // 横滑最小速度 px/s

    // JS:MutationObserver 移除含 placementTracking(推广帖标记)或 "Promoted/广告" 字样的推文
    private static final String ADBLOCK_JS =
        "(function(){" +
        "var CSS='[data-testid="placementTracking"]{display:none!important}'" +
        "+',div[data-testid="cellInnerDiv"]:has([data-testid="placementTracking"]){display:none!important}';" +
        "var st=document.createElement('style');st.textContent=CSS;document.documentElement.appendChild(st);" +
        "var kill=function(el){" +
        " var cell=el.closest('div[data-testid="cellInnerDiv"]')||el.closest('article');" +
        " if(cell){cell.style.display='none';cell.setAttribute('data-adblock-hidden','1');return true;}" +
        " el.style.display='none';return true;};" +
        "var sweep=function(){" +
        " document.querySelectorAll('[data-testid="placementTracking"]').forEach(kill);" +
        " document.querySelectorAll('span[data-testid="app-text-transition-container"]').forEach(function(s){" +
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

        final WebView webView = this.bridge.getWebView();
        webView.setWebViewClient(new AdBlockClient());

        // ---- 屏幕边缘横滑返回 ----
        edgePx = EDGE_DP * getResources().getDisplayMetrics().density;
        gestureDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null || e2 == null) return false;
                float dx = e2.getX() - e1.getX();
                float dy = Math.abs(e2.getY() - e1.getY());
                boolean horizontalEnough = Math.abs(dx) > 120 && dy < 120
                        && Math.abs(vx) > MIN_FLING_VX && Math.abs(vx) > Math.abs(vy) * 1.5f;
                if (!horizontalEnough) return false;
                float x1 = e1.getX();
                boolean fromLeftEdge  = x1 <= edgePx && dx > 0;
                boolean fromRightEdge = x1 >= webView.getWidth() - edgePx && dx < 0;
                if ((fromLeftEdge || fromRightEdge) && webView.canGoBack()) {
                    webView.goBack();
                    return true;
                }
                return false;
            }
        });
        webView.setOnTouchListener((v, ev) -> {
            gestureDetector.onTouchEvent(ev);
            return false; // 不消费,保证网页正常滚动/点击
        });

        // ---- 物理返回键:优先网页后退 ----
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack();
                } else {
                    finish();
                }
            }
        });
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
