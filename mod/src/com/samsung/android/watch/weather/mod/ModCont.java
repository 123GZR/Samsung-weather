package com.samsung.android.watch.weather.mod;

import O4.c;

/**
 * 协程 Continuation：落库调用默认 fire-and-forget（resumeWith 不阻塞）；
 * 诊断查询复用本类捕获挂起结果，可短轮询等待（docs/design.md §3 第 5 步）。
 */
public final class ModCont extends c {

    private final Object lock = new Object();
    private volatile Object result;

    public ModCont() {
        super(null);
    }

    @Override
    public Object invokeSuspend(Object value) {
        synchronized (lock) {
            this.result = value;
            lock.notifyAll();
        }
        return null;
    }

    /** 等待挂起结果，超时返回 null。 */
    public Object await(long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        synchronized (lock) {
            while (result == null) {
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
