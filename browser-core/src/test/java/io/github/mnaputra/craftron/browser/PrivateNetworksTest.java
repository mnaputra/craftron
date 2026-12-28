package io.github.mnaputra.craftron.browser;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PrivateNetworksTest {
    @ParameterizedTest
    @ValueSource(strings = {
            "http://localhost/", "http://LOCALHOST:8080/x", "http://app.localhost/", "http://localhost./",
            "http://127.0.0.1/", "http://127.255.1.2/", "http://0.0.0.0/",
            "http://10.1.2.3/", "http://172.16.0.1/", "http://172.31.255.255/", "http://192.168.0.1/",
            "http://169.254.169.254/", "http://100.64.0.1/", "http://224.0.0.1/", "http://255.255.255.255/",
            // Other spellings browsers understand
            "http://127.1/", "http://2130706433/", "http://0x7f000001/", "http://0x7f.1/", "http://0177.0.0.1/",
            "http://0xc0.0xa8.0.1/", "http://127.0.0.1./",
            "http://[::1]/", "http://[::]/", "http://[fe80::1]/", "http://[fc00::1]/", "http://[fd12:3456::1]:80/",
            "http://[::ffff:192.168.0.1]/", "http://[::ffff:7f00:1]/", "http://[64:ff9b::7f00:1]/",
            "http://router/", "http://nas.local/", "http://db.internal/", "http://printer.lan/", "http://x.home.arpa/",
            "https://youtube.com@127.0.0.1/", "https://a:b@localhost/", "https://127.0.0.1\\@youtube.com/",
    })
    void privateAddresses(String url) {
        assertTrue(PrivateNetworks.isPrivateUrl(url));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://www.youtube.com/watch?v=abc", "http://8.8.8.8/", "http://172.15.0.1/", "http://172.32.0.1/",
            "http://192.167.0.1/", "http://11.0.0.1/", "http://100.63.255.255/", "http://100.128.0.1/",
            "http://[2606:4700:4700::1111]/", "https://localhost.example.com/", "https://10.0.0.1.example.com/",
            "https://example.com/127.0.0.1", "https://example.com/?u=http://localhost/", "https://127.example/",
            "https://my_site.example.com/", "https://local.example.org/", "about:blank", "",
    })
    void publicAddresses(String url) {
        assertFalse(PrivateNetworks.isPrivateUrl(url));
    }

    @ParameterizedTest
    @CsvSource({
            "https://Example.COM/a, example.com",
            "https://example.com:8443?x=1, example.com",
            "https://user:p@ss@example.com./, example.com",
            "https://my_site.example/, my_site.example",
            "'https://example.com/?a={b|c}', example.com",
            "https://[2001:DB8::1]:80/, 2001:db8::1",
    })
    void findsTheHost(String url, String host) {
        assertEquals(host, PrivateNetworks.hostOf(url));
    }

    @Test
    void addressesWithoutHost() {
        assertNull(PrivateNetworks.hostOf(null));
        assertNull(PrivateNetworks.hostOf("about:blank"));
        assertNull(PrivateNetworks.hostOf("example.com"));
        assertNull(PrivateNetworks.hostOf("https:///path"));
    }
}
