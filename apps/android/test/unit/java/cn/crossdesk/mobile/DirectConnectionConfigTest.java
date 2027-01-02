package cn.crossdesk.mobile;

import org.junit.Test;
import java.util.Random;
import cn.crossdesk.mobile.settings.DirectConnectionConfig;
import static org.junit.Assert.*;

/** Unit, malformed-input, and stress tests for DirectConnectionConfig endpoint parsing. */
public class DirectConnectionConfigTest {
    @Test
    public void parsesValidIpv4DomainAndIpv6Endpoints() {
        assertArrayEquals(new String[]{"192.168.1.10", ""}, DirectConnectionConfig.splitDirectEndpoint("192.168.1.10"));
        assertArrayEquals(new String[]{"192.168.1.10", "52888"}, DirectConnectionConfig.splitDirectEndpoint(" 192.168.1.10:52888 "));
        assertArrayEquals(new String[]{"host.example.com", "443"}, DirectConnectionConfig.splitDirectEndpoint("host.example.com:443"));
        assertArrayEquals(new String[]{"::1", ""}, DirectConnectionConfig.splitDirectEndpoint("[::1]"));
        assertArrayEquals(new String[]{"::1", "52999"}, DirectConnectionConfig.splitDirectEndpoint("[::1]:52999"));
        assertArrayEquals(new String[]{"fe80::1", ""}, DirectConnectionConfig.splitDirectEndpoint("fe80::1"));
    }

    @Test
    public void preservesMalformedPortSuffixesForRejection() {
        String[] badIpv6Alpha = DirectConnectionConfig.splitDirectEndpoint("[::1]:abc");
        assertEquals("::1", badIpv6Alpha[0]);
        assertEquals("abc", badIpv6Alpha[1]);
        assertFalse(DirectConnectionConfig.isValidPort(badIpv6Alpha[1]));

        String[] badIpv6Range = DirectConnectionConfig.splitDirectEndpoint("[::1]:123456");
        assertEquals("::1", badIpv6Range[0]);
        assertEquals("123456", badIpv6Range[1]);
        assertFalse(DirectConnectionConfig.isValidPort(badIpv6Range[1]));

        String[] badIpv4Range = DirectConnectionConfig.splitDirectEndpoint("10.0.0.1:99999");
        assertEquals("10.0.0.1", badIpv4Range[0]);
        assertEquals("99999", badIpv4Range[1]);
        assertFalse(DirectConnectionConfig.isValidPort(badIpv4Range[1]));

        assertFalse(DirectConnectionConfig.isValidPort("0"));
        assertTrue(DirectConnectionConfig.isValidPort("1"));
        assertTrue(DirectConnectionConfig.isValidPort("52888"));
        assertTrue(DirectConnectionConfig.isValidPort("65535"));
        assertFalse(DirectConnectionConfig.isValidPort("65536"));
        assertFalse(DirectConnectionConfig.isValidPort(null));
        assertFalse(DirectConnectionConfig.isValidPort(""));
    }

    @Test
    public void handlesNullBlankAndUnclosedBrackets() {
        assertArrayEquals(new String[]{"", ""}, DirectConnectionConfig.splitDirectEndpoint(null));
        assertArrayEquals(new String[]{"", ""}, DirectConnectionConfig.splitDirectEndpoint("   \t\n "));
        assertArrayEquals(new String[]{"[::1", ""}, DirectConnectionConfig.splitDirectEndpoint("[::1"));
        assertArrayEquals(new String[]{"[::1]extra", ""}, DirectConnectionConfig.splitDirectEndpoint("[::1]extra"));
    }

    @Test
    public void stressRandomMalformedInputsNeverThrow() {
        final String alphabet = "0123456789abcdefABCDEF:.[]-_/ \t\nxyz";
        Random rng = new Random(0x5EED1234L);
        for (int i = 0; i < 10_000; i++) {
            int len = rng.nextInt(48);
            StringBuilder sb = new StringBuilder(len);
            for (int j = 0; j < len; j++) {
                sb.append(alphabet.charAt(rng.nextInt(alphabet.length())));
            }
            String[] parts = DirectConnectionConfig.splitDirectEndpoint(sb.toString());
            assertNotNull(parts);
            assertEquals(2, parts.length);
            assertNotNull(parts[0]);
            assertNotNull(parts[1]);
            // Verify validator never throws NumberFormatException on any output.
            DirectConnectionConfig.isValidPort(parts[1]);
        }
    }
}
