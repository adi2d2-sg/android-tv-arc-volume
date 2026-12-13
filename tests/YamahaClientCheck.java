package local.arcvolume;

public final class YamahaClientCheck {
    private static int checks;
    static void check(boolean ok) { checks++; if (!ok) throw new AssertionError("Check " + checks); }
    static void bad(String xml) throws Exception {
        try { YamahaClient.parsePower(xml); } catch (Exception expected) { checks++; return; }
        throw new AssertionError("Unsafe or unknown state accepted");
    }
    public static void main(String[] args) throws Exception {
        check(YamahaClient.validHost("192.168.1.2"));
        check(YamahaClient.validHost("10.0.0.2"));
        check(YamahaClient.validHost("172.16.1.2"));
        for (String host : new String[] {"example.com", "127.0.0.1", "8.8.8.8", "192.168.1.999",
                "192.168.1.2/path", "192.168.1.2:80", "172.32.1.2", "", "1.2.3"})
            check(!YamahaClient.validHost(host));
        String prefix = "<YAMAHA_AV RC=\"0\"><Main_Zone><Basic_Status><Power_Control><Power>";
        String suffix = "</Power></Power_Control></Basic_Status></Main_Zone></YAMAHA_AV>";
        check("On".equals(YamahaClient.parsePower(prefix + "On" + suffix)));
        check("Standby".equals(YamahaClient.parsePower(prefix + "Standby" + suffix)));
        bad(prefix + "Unknown" + suffix);
        bad("<YAMAHA_AV RC=\"0\"/>");
        bad("<YAMAHA_AV RC=\"1\"><Power>Standby</Power></YAMAHA_AV>");
        bad("<other RC=\"0\"><Power>Standby</Power></other>");
        bad("<!DOCTYPE a [<!ENTITY x SYSTEM 'file:///no'>]><YAMAHA_AV RC=\"0\"><Power>&x;</Power></YAMAHA_AV>");
        bad("<YAMAHA_AV RC=\"0\"><Power>On</Power><Power>Standby</Power></YAMAHA_AV>");
        String id = "uuid:00000000-0000-4000-8000-000000000001";
        check(YamahaDiscovery.validIdentity(id));
        check(!YamahaDiscovery.validIdentity("not-a-uuid"));
        check(YamahaDiscovery.matchesUsn("HTTP/1.1 200 OK\r\nUSN: " + id + "::device\r\n", id));
        check(!YamahaDiscovery.matchesUsn("USN: uuid:wrong::device", id));
        String description = "<root><device><manufacturer>YAMAHA CORPORATION</manufacturer>"
                + "<modelName>RX-V473</modelName><UDN>" + id + "</UDN></device></root>";
        check(YamahaDiscovery.matchesDescription(description, id));
        check(!YamahaDiscovery.matchesDescription(description.replace(id, "uuid:other"), id));
        check(!YamahaDiscovery.matchesDescription(description.replace("RX-V473", "RX-V577"), id));
        check(!YamahaDiscovery.matchesDescription(description.replace("YAMAHA", "OTHER"), id));
        String wireName = "[R]:<Set Osd Name> 50:47:41:56:52:2D:58:32:35:30:42:54";
        check("AVR-X250BT".equals(CecReceiverName.parse(wireName)));
        check("AVR-X250BT".equals(CecReceiverName.parse(wireName.replace("50:47", "5F:47"))));
        check(CecReceiverName.parse(wireName.replace("50:47", "40:47")) == null);
        check(CecReceiverName.parse(wireName.replace("[R]", "[S]")) == null);
        check(CecReceiverName.parse("[R]:<Set Osd Name> 50:47:00:41") == null);
        check(CecReceiverName.parse("[R]:<Set Osd Name> 50:47:41:4") == null);
        check(CecReceiverName.parse("[R]:<Report Audio Status> 50:7A:34") == null);
        System.out.println("Passed " + checks + " receiver-address and response checks");
    }
}
