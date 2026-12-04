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
        log("download.php hits:", sorted(set(re.findall(r'download\.php[^"\' <>]*', raw)))[:8])
        log("variant hints:", sorted(set(re.findall(r'(?:href|data-url)="([^"]*download[^"]*)"', raw)))[:12])
        log("anchor classes w/ download:", [ (a.get_attribute('class') or '') for a in page.query_selector_all('a') if 'download' in ((a.get_attribute('class') or '') + (a.get_attribute('href') or '')).lower()][:8])
        anchors = page.query_selector_all(SEL)
        log("download anchors on release page:", len(anchors))
        for a in anchors[:8]:
            log("   ", (a.get_attribute("href") or "")[:140], "|", (a.inner_text() or "").strip()[:30])

        queue = []
        for a in anchors:
            u = a.get_attribute("href")
            if not u:
                continue
            if u.startswith("#"):
                continue
            u = base + u if u.startswith("/") else u
            if u not in queue:
                queue.append(u)

        visited = set()
        depth = 0
        while queue and depth < 4:
            u = queue.pop(0)
            if u in visited:
                continue
            visited.add(u)
            log("=> GET", u[:160])
            r = ctx.request.get(u, headers={"Referer": page.url})
            if grab_zip(r, "   resp"):
                return
            try:
                page.goto(u, wait_until="domcontentloaded", timeout=60000)
            except Exception as e:
                log("   goto err", str(e)[:120]); continue
            wait_cloudflare(page, 25)
            log("   page title:", page.title())
            page.screenshot(path="hop-%d.png" % depth)
            newc = 0
            for b in page.query_selector_all(SEL):
                u2 = b.get_attribute("href")
                if not u2:
                    continue
                u2 = base + u2 if u2.startswith("/") else u2
                txt = (b.inner_text() or "").strip()
                log("   link:", u2[:140], "|", txt[:30])
                if u2 not in visited and u2 not in queue:
                    queue.append(u2); newc += 1
            if newc == 0:
                log(page.inner_text("body")[:800])
            depth += 1

        log("!! failed to obtain apk")
        sys.exit(5)

if __name__ == "__main__":
    main()
