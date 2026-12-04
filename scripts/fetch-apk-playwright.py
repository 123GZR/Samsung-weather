#!/usr/bin/env python3
"""阶段1 取件（CI 侧）：用真实 Chromium 过 Cloudflare，从 APKMirror / APKPure 下载原版 APK。

用法: python3 scripts/fetch-apk-playwright.py --out Weather-original.apk [--version 1.1.30.60]
说明: 受限于本地/云电脑出口，直连下载被 CF 拦截；本脚本在 GitHub Actions runner 上运行，
      产物作为 artifact 回传，APK 不入库（DEVELOPMENT.md §5/§7）。
"""
import argparse, os, re, sys, time

APP_PAGE = "https://www.apkmirror.com/apk/samsung-electronics-co-ltd/samsung-weather-watch-wear-os/"
SEARCH_PAGE = "https://www.apkmirror.com/?post_type=app_release&searchtype=apk&s=samsung+weather+watch"

def log(*a):
    print(*a, flush=True)

def wait_cloudflare(page, seconds=45):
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
            viewport={"width": 1440, "height": 900}, locale="en-US", accept_downloads=True)
        ctx.add_init_script("Object.defineProperty(navigator,'webdriver',{get:()=>undefined})")
        page = ctx.new_page()

        log("== open app page")
        page.goto(APP_PAGE, wait_until="domcontentloaded", timeout=90000)
        ok = wait_cloudflare(page)
        log("cf cleared:", ok, "title:", page.title())
        page.screenshot(path="app-page.png", full_page=False)

        if "404" in page.title() or "Not Found" in page.title():
            log("== app page slug stale, using search page")
            page.goto(SEARCH_PAGE, wait_until="domcontentloaded", timeout=90000)
            wait_cloudflare(page)
            html = page.content()
            cands = sorted(set(re.findall(r'href="(/apk/[a-z0-9\-]+/[a-z0-9\-]*weather[a-z0-9\-]*/)"', html)))
            log("search candidates:", cands[:10])
            if not cands:
                log(page.inner_text("body")[:1200])
                sys.exit(6)
            page.goto("https://www.apkmirror.com" + cands[0], wait_until="domcontentloaded", timeout=90000)
            wait_cloudflare(page)
            log("resolved app page:", page.url, page.title())

        html = page.content()
        base = re.sub(r'^https://www\.apkmirror\.com', '', page.url)
        links = sorted(set(re.findall(re.escape(base) + r'([^"]*?-release/)', html)))
        links = [base + l for l in links]
        log("base:", base)
        log("version links:", links[:20])

        def vkey(u):
            m = re.search(r'-(\d+)-(\d+)-(\d+)-(\d+)-release', u)
            return tuple(int(x) for x in m.groups()) if m else (0,0,0,0)

        if not links:
            log("!! no version links found; dumping page text")
            log(page.inner_text("body")[:1500])
            sys.exit(2)

        target = max(links, key=vkey)  # 默认取列表里版本号最高的
        for u in sorted(links, key=vkey):
            if args.version and args.version in u.replace("-", "."):
                target = u
        log("chosen:", target)

        page.goto("https://www.apkmirror.com" + target, wait_until="domcontentloaded", timeout=90000)
        wait_cloudflare(page)
        log("version page title:", page.title())
        page.screenshot(path="version-page.png")

        # 版本页：进入 /download/ 页
        dl = page.query_selector('a[href*="/download/"]')
        if not dl:
            log("!! no download link on version page")
            log(page.inner_text("body")[:1500])
            sys.exit(3)
        href = dl.get_attribute("href")
        log("download page href:", href)
        page.goto("https://www.apkmirror.com" + href if href.startswith("/") else href, wait_until="domcontentloaded", timeout=90000)
        wait_cloudflare(page)
        page.screenshot(path="download-page.png")
        log("download page title:", page.title())

        # 下载页：找 download.php 的 key 链接
        anchors = page.query_selector_all('a[href*="download.php"]')
        log("download.php anchors:", len(anchors))
        for a in anchors:
            log("   ", (a.get_attribute("href") or "")[:160], "|", (a.inner_text() or "").strip()[:40])
        if not anchors:
            log("!! no download.php anchors")
            log(page.content()[:2000])
            sys.exit(4)
        final = anchors[0].get_attribute("href")
        final = "https://www.apkmirror.com" + final if final.startswith("/") else final

        log("== fetching final:", final)
        resp = ctx.request.get(final, headers={"Referer": page.url})
        log("final status:", resp.status, resp.headers.get("content-type"), resp.headers.get("content-length"))
        body = resp.body()
        if body[:2] == b"PK":
            open(args.out, "wb").write(body)
            log("saved as zip/apk, bytes =", len(body))
            sys.exit(0)

        # 最终页可能还有一层按钮
        page.goto(final, wait_until="domcontentloaded", timeout=90000)
        wait_cloudflare(page)
        page.screenshot(path="final-page.png")
        anchors = page.query_selector_all('a[href*="download.php"], a#downloadButton, a[rel="nofollow"]')
        log("second-level anchors:", len(anchors))
        for a in anchors[:6]:
            log("   ", (a.get_attribute("href") or "")[:160])
        if anchors:
            f2 = anchors[0].get_attribute("href")
            f2 = "https://www.apkmirror.com" + f2 if f2.startswith("/") else f2
            r2 = ctx.request.get(f2, headers={"Referer": page.url})
            b2 = r2.body()
            log("second fetch:", r2.status, r2.headers.get("content-type"), len(b2))
            if b2[:2] == b"PK":
                open(args.out, "wb").write(b2)
                log("saved, bytes =", len(b2))
                sys.exit(0)
        log("!! failed")
        sys.exit(5)

if __name__ == "__main__":
    main()
