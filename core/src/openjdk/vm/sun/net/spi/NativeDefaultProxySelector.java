/*
 * JNode native replacement for sun.net.spi.DefaultProxySelector.
 */
package sun.net.spi;

import java.net.Proxy;

/**
 * @see sun.net.spi.DefaultProxySelector
 */
class NativeDefaultProxySelector {

    /**
     * @see DefaultProxySelector#init()
     */
    private static boolean init() {
        // No OS-level proxy configuration on JNode.
        return false;
    }

    /**
     * @see DefaultProxySelector#getSystemProxy(String, String)
     */
    private static Proxy getSystemProxy(DefaultProxySelector selector,
                                        String protocol, String host) {
        return null;
    }
}
