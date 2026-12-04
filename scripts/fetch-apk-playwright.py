#!/usr/bin/env python3
"""阶段1 取件（CI 侧）：真实 Chrome 过 Cloudflare，按 APKMirror 页面流程点击下载原版 APK。

用法: xvfb-run -a python3 scripts/fetch-apk-playwright.py --out Weather-original.apk [--version 1.1.30.60]
产物: APK 文件 + 若干截图 + page-dump.html（诊断用），作为 CI artifact 回传。
"""
import argparse, re, sys, time

SEARCH_PAGE = "https://www.apkmirror.com/?post_type=app_release&searchtype=apk&s=samsung+weather+watch"
BASE = "https://www.apkmirror.com"


def log(*a):
    print(*a, flush=True)


def wait_cloudflare(page, seconds=75):
    end = time.time() + seconds
    while time.time() < end:
        try:
            title = page.title()
            body = page.content()
        except Exception:
            time.sleep(3)
            continue
        low = body.lower()
        if ("Just a moment" not in title and "Attention Required" not in title
                and "cf-browser-verification" not in low and "cf-error-details" not in low):
            return True
        time.sleep(4)
    return False


def goto_robust(page, url, tries=3, timeout=90000):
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


def vkey(u):
    m = re.search(r'-(\d+)-(\d+)-(\d+)-(\d+)-release', u)
    return tuple(int(x) for x in m.groups()) if m else (0, 0, 0, 0)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default="Weather-original.apk")
    ap.add_argument("--version", default="")
    args = ap.parse_args()

    from playwright.sync_api import sync_playwright

    with sync_playwright() as p:
        kw = dict(headless=False, args=["--disable-blink-features=AutomationControlled",
                                        "--no-sandbox", "--disable-dev-shm-usage"])
        try:
            browser = p.chromium.launch(channel="chrome", **kw)
        except Exception as e:
            log("chrome channel failed, fallback:", str(e)[:100])
            browser = p.chromium.launch(**kw)
        ctx = browser.new_context(
            user_agent="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
            viewport={"width": 1440, "height": 1000}, locale="en-US", accept_downloads=True)
        ctx.add_init_script("Object.defineProperty(navigator,'webdriver',{get:()=>undefined})")
        page = ctx.new_page()

        log("== search")
        goto_robust(page, SEARCH_PAGE)
        html = page.content()
        rel = sorted(set(re.findall(r'href="(/apk/[^"]*?weather[^"]*?-release/)"', html)))
        log("releases:", len(rel))
        if not rel:
            log(html[:800]); sys.exit(2)
        target = max(rel, key=vkey)
        if args.version:
            for u in rel:
                if args.version in u.replace("-", "."):
                    target = u
        log("target:", target)

        ok = goto_robust(page, BASE + target)
        log("release page cf_ok:", ok, "title:", page.title())
        html = page.content()
        variants = sorted(set(re.findall(r'href="([^"]*-android-apk-download/)"', html)))
        if not variants:
            log("no variant page"); sys.exit(3)
        vurl = BASE + variants[0]
        log("variant:", vurl)
        ok = goto_robust(page, vurl)
        log("variant cf_ok:", ok, "title:", page.title())

        open("page-dump.html", "w", encoding="utf-8").write(page.content())
        body_text = page.inner_text("body")
        log("has DOWNLOAD APK text:", "DOWNLOAD APK" in body_text.upper())

        # 逐个点击候选下载按钮，直到触发下载
        candidates = [
            'a.downloadButton', 'a:has-text("DOWNLOAD APK")', 'button:has-text("DOWNLOAD APK")',
            'a:has-text("Download APK")', 'a[href*="download.php"]', 'a[href*="download/"]',
        ]
        for sel in candidates:
            try:
                el = page.query_selector(sel)
            except Exception:
                el = None
            if not el:
                continue
            log("== click", sel, "| text:", (el.inner_text() or "").strip()[:40],
                "| href:", (el.get_attribute("href") or "")[:100])
            try:
                with page.expect_download(timeout=90000) as dl:
                    el.click()
                d = dl.value
                d.save_as(args.out)
                log("SAVED (direct download):", args.out, d.suggested_filename)
                return
            except Exception as e:
                log("   no direct download:", str(e)[:100])

            wait_cloudflare(page, 40)
            log("   now at:", page.url, "title:", page.title())
            page.screenshot(path="after-click.png")
            open("page-dump2.html", "w", encoding="utf-8").write(page.content())

            # 第二跳：确认页上的 "here"/again 链接
            links = page.query_selector_all('a[href*="download.php"], a:has-text("here"), a:has-text("click here")')
            for a in links[:5]:
                href = a.get_attribute("href") or ""
                log("   hop link:", href[:120])
                if not href:
                    continue
                u = BASE + href if href.startswith("/") else href
                try:
                    with page.expect_download(timeout=60000) as dl2:
                        page.goto(u)
                    d2 = dl2.value
                    d2.save_as(args.out)
                    log("SAVED (hop download):", args.out)
                    return
                except Exception as e:
                    log("   hop no download:", str(e)[:80])
                    try:
                        r = ctx.request.get(u, headers={"Referer": page.url})
                        b = r.body()
                        log("   hop resp:", r.status, r.headers.get("content-type"), len(b))
                        if b[:2] == b"PK" and len(b) > 1_000_000:
                            open(args.out, "wb").write(b)
                            log("SAVED (hop request):", args.out, len(b))
                            return
                    except Exception as e2:
                        log("   hop req err:", str(e2)[:80])

        log("!! failed")
        sys.exit(5)


if __name__ == "__main__":
    main()
