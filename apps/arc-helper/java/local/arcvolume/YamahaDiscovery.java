package local.arcvolume;

import java.io.*;
import java.net.*;
import java.util.Locale;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.*;

/** Resolves DHCP addresses, verifying the provisioned UPnP UUID before control. */
public final class YamahaDiscovery {
    static boolean validIdentity(String id) {
        return id != null && id.matches("uuid:[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");
    }
    public static String resolve(String identity, String cached) throws Exception {
        if (!validIdentity(identity)) throw new IOException("Receiver identity not configured");
        if (YamahaClient.validHost(cached)) {
            try { verify(cached, identity); return cached; } catch (Exception ignored) { }
        }
        byte[] query = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\n"
                + "MAN: \"ssdp:discover\"\r\nMX: 1\r\n"
                + "ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n").getBytes("US-ASCII");
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setSoTimeout(500);
            DatagramPacket request = new DatagramPacket(query, query.length,
                    InetAddress.getByName("239.255.255.250"), 1900);
            socket.send(request);
            long end = System.nanoTime() + 3000000000L;
            byte[] buffer = new byte[8192];
            while (System.nanoTime() < end) {
                DatagramPacket response = new DatagramPacket(buffer, buffer.length);
                try { socket.receive(response); } catch (SocketTimeoutException ignored) { continue; }
                String text = new String(response.getData(), 0, response.getLength(), "UTF-8");
                if (!matchesUsn(text, identity)) continue;
                String host = response.getAddress().getHostAddress();
                if (!YamahaClient.validHost(host)) continue;
                verify(host, identity);
                return host;
            }
        }
        throw new IOException("Configured Yamaha not discovered");
    }
    static boolean matchesUsn(String response, String identity) {
        for (String line : response.split("\r?\n")) {
            if (line.toLowerCase(Locale.US).startsWith("usn:")) {
                String value = line.substring(4).trim().split("::", 2)[0];
                return value.equalsIgnoreCase(identity);
            }
        }
        return false;
    }
    private static void verify(String host, String identity) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(
                "http://" + host + ":8080/MediaRenderer/desc.xml").openConnection();
        connection.setConnectTimeout(2000);
        connection.setReadTimeout(2000);
        connection.setInstanceFollowRedirects(false);
        try {
            if (connection.getResponseCode() != 200) throw new IOException("No receiver description");
            try (InputStream in = connection.getInputStream();
                 ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[2048];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    if (bytes.size() + count > 65536) throw new IOException("Description too large");
                    bytes.write(buffer, 0, count);
                }
                if (!matchesDescription(bytes.toString("UTF-8"), identity))
                    throw new IOException("Receiver identity mismatch");
            }
        } finally { connection.disconnect(); }
    }
    static boolean matchesDescription(String xml, String identity) throws Exception {
        if (xml.contains("<!DOCTYPE") || xml.contains("<!ENTITY")) throw new IOException("DTD refused");
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setExpandEntityReferences(false);
        Document doc = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes("UTF-8")));
        NodeList devices = doc.getElementsByTagName("device");
        if (devices.getLength() == 0) return false;
        Element receiver = (Element) devices.item(0);
        return identity.equalsIgnoreCase(field(receiver, "UDN"))
                && "RX-V473".equals(field(receiver, "modelName"))
                && field(receiver, "manufacturer").toUpperCase(Locale.US).contains("YAMAHA");
    }
    private static String field(Element device, String name) {
        for (Node n = device.getFirstChild(); n != null; n = n.getNextSibling())
            if (n instanceof Element && name.equals(n.getNodeName())) return n.getTextContent().trim();
        return "";
    }
}
