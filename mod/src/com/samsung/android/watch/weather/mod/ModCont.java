package com.samsung.android.watch.weather.mod;

import M4.d;
import M4.i;

/**
 * 协程 Continuation：落库调用默认 fire-and-forget（resumeWith 只记录结果）；
 * 诊断查询复用本类捕获挂起结果，可短轮询等待（docs/design.md §3 第 5 步）。
 *
 * [MOD] mod.4 修正：原实现 extends O4.c 且 super(null)，运行时官方协程机器在
 * 构造自己的 ContinuationImpl 时会调用本对象的 getContext()，而 O4.c.getContext()
 * 对 null context 做 checkNotNull → NPE，导致落库链所有调用抛
 * InvocationTargetException（根因见 docs/verify.md V1）。这里改为只实现 M4.d：
 * getContext() 返回 EmptyCoroutineContext（M4.j.a），resumeWith() 仅记录结果。
 */
public final class ModCont implements d {

    private static volatile i emptyContext;

    private final Object lock = new Object();
    private volatile Object result;
    private volatile boolean done;

    public ModCont() {
    }

    @Override
    public i getContext() {
        i ctx = emptyContext;
        if (ctx != null) {
            return ctx;
        }
        try {
            ctx = (i) Class.forName("M4.j").getField("a").get(null);
        } catch (Throwable ignored) {
            // 取不到时返回 null 会让官方代码以 InvocationTargetException 暴露，便于日志定位
        }
        emptyContext = ctx;
        return ctx;
    }

    @Override
    public void resumeWith(Object value) {
        synchronized (lock) {
            this.result = value;
            this.done = true;
            lock.notifyAll();
        }
    }

    /** 等待挂起结果，超时返回 null。 */
    public Object await(long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        synchronized (lock) {
            while (!done) {
                long left = deadline - System.currentTimeMillis();
                if (left <= 0) {
                    break;
                }
                try {
                    lock.wait(left);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            return result;
        }
    }
}
