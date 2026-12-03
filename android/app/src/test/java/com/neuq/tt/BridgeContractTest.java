package com.neuq.tt;

import static com.google.common.truth.Truth.assertThat;

import android.webkit.JavascriptInterface;

import org.junit.Test;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * 桥接契约：Bridge 上每个 {@code @JavascriptInterface} 方法都必须在 {@link BridgeContract} 里登记，
 * 反之清单里也不能有 Bridge 上不存在的方法。
 *
 * <p>只锁名字，不锁签名——参数个数变了 JS 照样会传错，那种事只能靠真机点一遍，
 * 但改名这件事是完全可以在 CI 里拦住的。
 */
public class BridgeContractTest {

    @Test public void bridgeExposesExactlyTheDeclaredMethods() {
        Set<String> actual = new HashSet<>();
        for (Method m : Bridge.class.getDeclaredMethods()) {
            if (m.isAnnotationPresent(JavascriptInterface.class)) actual.add(m.getName());
        }
        assertThat(actual).containsExactlyElementsIn(Arrays.asList(BridgeContract.METHODS));
    }

    @Test public void contractHasNoDuplicates() {
        Set<String> seen = new HashSet<>();
        for (String m : BridgeContract.METHODS) {
            assertThat(seen.add(m)).isTrue();
        }
    }

    @Test public void contractIsNotEmpty() {
        // 37 个是 6.4.2 时点的数量；这个断言只是防止清单被误清空，不跟着版本更新
        assertThat(BridgeContract.METHODS.length).isAtLeast(30);
    }
}
