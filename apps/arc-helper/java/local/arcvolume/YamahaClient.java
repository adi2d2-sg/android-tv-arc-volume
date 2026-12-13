package local.arcvolume;

import java.io.*;
import java.net.*;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.*;

/** Local Yamaha XML API. No power toggle, input, volume or standby commands. */
public final class YamahaClient {
    private final String host;
    public YamahaClient(String host) {
        if (!validHost(host)) throw new IllegalArgumentException("Enter a private IPv4 address");
        this.host = host;
    }
    public static boolean validHost(String host) {
        if (host == null || !host.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) return false;
        String[] parts = host.split("\\.");
        int[] n = new int[4];
        for (int i = 0; i < 4; i++) {
            n[i] = Integer.parseInt(parts[i]);
            if (n[i] > 255) return false;
        }
        return n[0] == 10 || (n[0] == 192 && n[1] == 168)
                || (n[0] == 172 && n[1] >= 16 && n[1] <= 31);
    }
    public String power() throws Exception {
        return parsePower(request("GET", "<Basic_Status>GetParam</Basic_Status>"));
    }
    public void powerOn() throws Exception {
        parseResponse(request("PUT", "<Power_Control><Power>On</Power></Power_Control>"));
    }
    private String request(String command, String payload) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(
                "http://" + host + "/YamahaRemoteControl/ctrl").openConnection();
        connection.setConnectTimeout(3000);
        connection.setReadTimeout(3000);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestMethod("POST");
        connection.setDoOutput(true);
        connection.setRequestProperty("Content-Type", "text/xml; charset=UTF-8");
        byte[] body = ("<YAMAHA_AV cmd=\"" + command + "\"><Main_Zone>" + payload
                + "</Main_Zone></YAMAHA_AV>").getBytes("UTF-8");
        connection.setFixedLengthStreamingMode(body.length);
        try {
            try (OutputStream out = connection.getOutputStream()) { out.write(body); }
            if (connection.getResponseCode() != 200) throw new IOException("Receiver HTTP error");
            try (InputStream in = connection.getInputStream();
                 ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[2048];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    if (bytes.size() + count > 65536) throw new IOException("Response too large");
                    bytes.write(buffer, 0, count);
                }
                return bytes.toString("UTF-8");
            }
        } finally { connection.disconnect(); }
    }
    static Document parseResponse(String xml) throws Exception {
        // Refuse DTDs/entities before parsing on both desktop Java and Android.
        if (xml.contains("<!DOCTYPE") || xml.contains("<!ENTITY")) throw new IOException("DTD refused");
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setExpandEntityReferences(false);
        Document doc = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes("UTF-8")));
        Element root = doc.getDocumentElement();
        if (!"YAMAHA_AV".equals(root.getTagName()) || !"0".equals(root.getAttribute("RC")))
            throw new IOException("Receiver rejected command");
        return doc;
    }
    static String parsePower(String xml) throws Exception {
        NodeList values = parseResponse(xml).getElementsByTagName("Power");
        if (values.getLength() != 1) throw new IOException("Missing power state");
        String state = values.item(0).getTextContent().trim();
        if (!"On".equals(state) && !"Standby".equals(state)) throw new IOException("Unknown power state");
        return state;
    }
}
