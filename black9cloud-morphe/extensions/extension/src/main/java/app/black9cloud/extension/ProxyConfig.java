package app.black9cloud.extension;

import android.content.Context;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.util.Collections;
import java.util.List;
import java.util.Properties;

/**
 * Installs the proxy a patch configured. The host, port and type are read from the assets of
 * the app, so no username or password is ever stored in the app: a proxy that needs
 * authentication asks for it at runtime.
 */
public final class ProxyConfig {

    private ProxyConfig() {
    }

    /**
     * Called by the patched app at the start of {@code Application.onCreate()}.
     */
    public static void applyFromAssets(Context context) {
        Properties properties = B9CProps.read(context, "b9c_proxy.properties");
        if (properties == null) {
            return;
        }

        String host = properties.getProperty("host", "").trim();
        int port = B9CProps.integer(properties, "port", 1080);
        if (host.isEmpty() || port < 1 || port > 65535) {
            return;
        }

        Proxy.Type type = toProxyType(properties.getProperty("type", "SOCKS5"));
        boolean failClosed = B9CProps.bool(properties, "failClosed", true);

        install(type, host, port, failClosed);
    }

    private static Proxy.Type toProxyType(String value) {
        String type = value == null ? "" : value.trim().toUpperCase();
        switch (type) {
            case "HTTP":
            case "HTTPS":
                return Proxy.Type.HTTP;
            case "SOCKS":
            case "SOCKS5":
            default:
                return Proxy.Type.SOCKS;
        }
    }

    private static void install(Proxy.Type type, String host, int port, boolean failClosed) {
        // An unresolved address keeps the DNS lookup off the app start thread.
        Proxy proxy = new Proxy(type, InetSocketAddress.createUnresolved(host, port));

        ProxySelector.setDefault(new ProxySelector() {
            private boolean directFallback;

            @Override
            public List<Proxy> select(URI uri) {
                if (directFallback) {
                    return Collections.singletonList(Proxy.NO_PROXY);
                }
                return Collections.singletonList(proxy);
            }

            @Override
            public void connectFailed(URI uri, SocketAddress socketAddress, IOException error) {
                // Fail closed keeps blocking the traffic. Otherwise fall back to a direct
                // connection, which is what the user asked for with the option off.
                directFallback = !failClosed;
            }
        });

        // Clients that do not use ProxySelector read the system properties instead.
        System.setProperty("proxySet", "true");
        if (type == Proxy.Type.SOCKS) {
            System.setProperty("socksProxyHost", host);
            System.setProperty("socksProxyPort", String.valueOf(port));
        } else {
            System.setProperty("http.proxyHost", host);
            System.setProperty("http.proxyPort", String.valueOf(port));
            System.setProperty("https.proxyHost", host);
            System.setProperty("https.proxyPort", String.valueOf(port));
        }
    }
}
