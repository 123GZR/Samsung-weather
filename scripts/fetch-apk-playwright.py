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

def wait_cloudflare(page, seconds=75):
    """等待 Cloudflare 挑战通过：标题不含 Just a moment，且正文不是 CF 拦截页。"""
    end = time.time() + seconds
    while time.time() < end:
        try:
            title = page.title()
            body = page.content()
        except Exception:
            time.sleep(3); continue
        low = body.lower()
        blocked = ("Just a moment" in title or "Attention Required" in title
                   or "cf-browser-verification" in low or "cf-error-details" in low)
        if not blocked:
            return True
        time.sleep(4)
    return False


def goto_robust(page, url, tries=3, timeout=90000):
    """带 CF 重试的页面跳转。"""
    for i in range(tries):
        try:
            page.goto(url, wait_until="domcontentloaded", timeout=timeout)
        except Exception as e:
            log("   goto error:", str(e)[:120])
        if wait_cloudflare(page):
            return True
        log("   CF blocked, reload", i + 1, "/", tries)
        time.sleep(5)
        try:
            page.reload(wait_until="domcontentloaded", timeout=timeout)
        except Exception:
            pass
    return False

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default="Weather-original.apk")
    ap.add_argument("--version", default="")
    args = ap.parse_args()

    from playwright.sync_api import sync_playwright

    with sync_playwright() as p:
        # 真 Chrome + 非 headless（配 xvfb）更容易过 Cloudflare 托管挑战
        launch_kwargs = dict(headless=False, args=[
            "--disable-blink-features=AutomationControlled",
            "--no-sandbox", "--disable-dev-shm-usage"])
        try:
            browser = p.chromium.launch(channel="chrome", **launch_kwargs)
        except Exception as e:
            log("chrome channel failed, fallback bundled chromium:", str(e)[:120])
            browser = p.chromium.launch(**launch_kwargs)
        ctx = browser.new_context(
            user_agent="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
            viewport={"width": 1440, "height": 1000}, locale="en-US", accept_downloads=True)
        ctx.add_init_script("Object.defineProperty(navigator,'webdriver',{get:()=>undefined})")
        page = ctx.new_page()

        log("== search page")
        goto_robust(page, SEARCH_PAGE)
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

        target = None
        for u in rel:
            if args.version and args.version in u.replace("-", "."):
                target = u
        target = target or max(rel, key=vkey)
        log("chosen release page:", target)

        base = "https://www.apkmirror.com"
        ok = goto_robust(page, base + target)
        log("release page title:", page.title(), "cf_ok=", ok)
        page.screenshot(path="release-page.png")

        SEL = 'a[href*="download.php"], a[href*="/download/"], a.downloadButton, a[rel="nofollow"][href*="download"]'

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

        raw = page.content()
        log("html len:", len(raw))

        # 1) release 页 → 变体下载页（...-android-apk-download/）
        variants = sorted(set(re.findall(r'href="([^"]*-android-apk-download/)"', raw)))
        log("variant pages:", variants[:5])
        if not variants:
            log("!! no variant page"); log(page.inner_text("body")[:800]); sys.exit(4)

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

        for v in variants[:3]:
            vurl = base + v if v.startswith("/") else v
            if not goto_robust(page, vurl):
                log("   variant page CF blocked, skip")
                continue
            log("   variant page:", page.title())
            page.screenshot(path="variant-page.png")
            html = page.content()
            keys = sorted(set(re.findall(r'href="([^"]*download\.php\?[^"]*)"', html)))
            log("   download.php links:", [k[:120] for k in keys[:4]])
            if not keys:
                allhref = sorted(set(re.findall(r'href="([^"]*)"', html)))
                log("   all hrefs containing dl:", [h[:120] for h in allhref if 'down' in h.lower()][:20])
                log("   page text head:", page.inner_text("body")[:700].replace("\n"," | "))
            for k in keys:
                kurl = base + k.replace("&amp;", "&") if k.startswith("/") else k.replace("&amp;", "&")
                r = ctx.request.get(kurl, headers={"Referer": page.url})
                if grab_zip(r, "   resp"):
                    return
                # 中间确认页再抓一次
                try:
                    page.goto(kurl, wait_until="domcontentloaded", timeout=60000)
                    wait_cloudflare(page, 20)
                    html2 = page.content()
                    keys2 = sorted(set(re.findall(r'href="([^"]*download\.php\?[^"]*)"', html2)))
                    for k2 in keys2[:3]:
                        k2u = base + k2.replace("&amp;", "&") if k2.startswith("/") else k2.replace("&amp;", "&")
                        if grab_zip(ctx.request.get(k2u, headers={"Referer": page.url}), "   resp2"):
                            return
                except Exception as e:
                    log("   hop err", str(e)[:100])

        log("!! failed to obtain apk")
        sys.exit(5)

if __name__ == "__main__":
    main()
