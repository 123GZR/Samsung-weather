package com.samsung.android.watch.weather.mod;

import O4.c;

/**
 * fire-and-forget 协程 Continuation：resumeWith 不阻塞等待，
 * 落库挂起到 Room 调度器后由官方协程自行完成（docs/design.md §3 第 5 步）。
 */
public final class ModCont extends c {

    public ModCont() {
        super(null);
    }

    @Override
    public Object invokeSuspend(Object value) {
        return null;
    }
}
