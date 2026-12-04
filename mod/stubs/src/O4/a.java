package O4;

import M4.d;

/**
 * 最小桩声明：协程 CoroutineImpl 基类。仅用于编译，不打进 dex。
 */
public abstract class a {
    private final d completion;

    protected a(d completion) {
        this.completion = completion;
    }

    public d create(Object obj, d continuation) {
        return null;
    }

    public abstract Object invokeSuspend(Object value);

    public d getCompletion() {
        return completion;
    }
}
