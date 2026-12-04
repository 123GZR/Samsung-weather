#!/usr/bin/env python3
"""阶段1 取件（CI 侧）：真实 Chromium 过 Cloudflare，从 APKMirror 下载原版 APK。

用法: python3 scripts/fetch-apk-playwright.py --out Weather-original.apk [--version 1.1.30.60]
说明: 云电脑与本地出口直连 apkmirror/apkpure 会被墙或 CF 拦截，本脚本在 GitHub Actions
      runner 上运行，产物作为 artifact 回传；APK 不入库（DEVELOPMENT.md §5/§7）。
"""
import argparse, os, re, sys, time

SEARCH_PAGE = "https://www.apkmirror.com/?post_type=app_release&searchtype=apk&s=samsung+weather+watch"

def log(*a):
    print(*a, flush=True)

def wait_cloudflare(page, seconds=60):
    end = time.time() + seconds
    while time.time() < end:
        try:
            title = page.title()
        except Exception:
            title = ""
        if "Just a moment" not in title and "Attention Required" not in title:
            return True
        time.sleep(3)
    return False

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default="Weather-original.apk")
    ap.add_argument("--version", default="")
    args = ap.parse_args()

    from playwright.sync_api import sync_playwright

    with sync_playwright() as p:
        browser = p.chromium.launch(headless=True, args=["--disable-blink-features=AutomationControlled"])
        ctx = browser.new_context(
            user_agent="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
            viewport={"width": 1440, "height": 1000}, locale="en-US", accept_downloads=True)
        ctx.add_init_script("Object.defineProperty(navigator,'webdriver',{get:()=>undefined})")
        page = ctx.new_page()

        log("== search page")
        page.goto(SEARCH_PAGE, wait_until="domcontentloaded", timeout=90000)
        wait_cloudflare(page)
        log("title:", page.title())
        html = page.content()
        rel = sorted(set(re.findall(r'href="(/apk/[^"]*?weather[^"]*?-release/)"', html)))
        log("release links:", rel[:12])
        if not rel:
            anchors = re.findall(r'href="(/apk/[^"]*)"', html)
            log("any /apk/ hrefs:", sorted(set(anchors))[:20])
            sys.exit(2)

        def vkey(u):
            m = re.search(r'-(\d+)-(\d+)-(\d+)-(\d+)-release', u)
            return tuple(int(x) for x in m.groups()) if m else (0, 0, 0, 0)

        target = rel[0] if not args.version else None
        for u in rel:
            if args.version and args.version in u.replace("-", "."):
                target = u
        target = target or rel[0]
        log("chosen release page:", target)

        base = "https://www.apkmirror.com"
        page.goto(base + target, wait_until="domcontentloaded", timeout=90000)
        wait_cloudflare(page)
        log("release page title:", page.title())
        page.screenshot(path="release-page.png")

        dl = page.query_selector('a[href*="/download/"]')
        if not dl:
            log("!! no /download/ link"); log(page.inner_text("body")[:1200]); sys.exit(3)
        href = dl.get_attribute("href")
        log("=> download page:", href)
        page.goto(base + href if href.startswith("/") else href, wait_until="domcontentloaded", timeout=90000)
        wait_cloudflare(page)
        log("download page title:", page.title())
        page.screenshot(path="download-page.png")

        def grab_zip(resp, tag):
            try:
                body = resp.body()
            except Exception as e:
                log(tag, "body error", e); return False
            log(tag, "status", resp.status, resp.headers.get("content-type"), len(body))
            if body[:2] == b"PK" and len(body) > 1_000_000:
                open(args.out, "wb").write(body)
                log("SAVED", args.out, len(body))
                return True
            return False

        # 下载页通常有两个入口：第一个是带 key 的 download.php
        anchors = page.query_selector_all('a[href*="download.php"]')
        log("download.php anchors:", len(anchors))
        for a in anchors[:6]:
            log("   ", (a.get_attribute("href") or "")[:140], "|", (a.inner_text() or "").strip()[:30])
        if not anchors:
            log(page.content()[:1500]); sys.exit(4)

        for a in anchors:
            u = a.get_attribute("href")
            u = base + u if u.startswith("/") else u
            r = ctx.request.get(u, headers={"Referer": page.url})
            if grab_zip(r, "  fetch"):
                return
            # 若返回的是中间页，再从中间页抓一次按钮链接
            try:
                page.goto(u, wait_until="domcontentloaded", timeout=60000)
            except Exception:
                continue
            wait_cloudflare(page, 20)
            page.screenshot(path="hop-page.png")
            for b in page.query_selector_all('a[href*="download.php"]')[:4]:
                u2 = b.get_attribute("href")
                u2 = base + u2 if u2.startswith("/") else u2
                r2 = ctx.request.get(u2, headers={"Referer": page.url})
                if grab_zip(r2, "  fetch2"):
                    return

        log("!! failed to obtain apk")
        sys.exit(5)

if __name__ == "__main__":
    main()
