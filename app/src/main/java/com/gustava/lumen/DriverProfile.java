package com.gustava.lumen;

import java.util.Locale;
import java.util.UUID;
import java.util.Arrays;

/** A verified, device-specific GATT protocol. Discovery alone cannot infer command bytes. */
public final class DriverProfile {
    public final UUID service, characteristic;
    private final byte[] on, off;
    public DriverProfile(String service, String characteristic, String on, String off) {
        this.service = uuid(service); this.characteristic = uuid(characteristic);
        this.on = parseHex(on); this.off = parseHex(off);
        if (Arrays.equals(this.on, this.off)) throw new IllegalArgumentException("ON = OFF");
    }
    public static UUID uuid(String input) {
        String s = input.trim().toLowerCase(Locale.ROOT);
        if (s.matches("[0-9a-f]{4}")) s = "0000" + s + "-0000-1000-8000-00805f9b34fb";
        if (s.matches("[0-9a-f]{8}")) s = s + "-0000-1000-8000-00805f9b34fb";
        if (!s.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) throw new IllegalArgumentException("UUID");
        return UUID.fromString(s);
    }
    public static byte[] parseHex(String value) {
        String s = value.replaceAll("[\\s:,-]", "");
        if (s.length() < 2 || s.length() > 40 || (s.length() & 1) != 0 || !s.matches("[0-9a-fA-F]+")) throw new IllegalArgumentException("HEX (1–20 bytes)");
        byte[] out = new byte[s.length()/2];
        for (int i=0;i<out.length;i++) out[i] = (byte)Integer.parseInt(s.substring(i*2,i*2+2),16);
        return out;
    }
    public static String hex(byte[] b) {
        if (b == null) return "";
        StringBuilder s=new StringBuilder();
        for (byte x : b) { if (s.length()>0) s.append(' '); s.append(String.format(Locale.ROOT,"%02X",x & 255)); }
        return s.toString();
    }
    public byte[] command(boolean enabled) { return (enabled?on:off).clone(); }
    public boolean matches(UUID s, UUID c) { return service.equals(s) && characteristic.equals(c); }
    public static boolean isCandidate(String name) { return name != null && name.trim().toLowerCase(Locale.ROOT).startsWith("lightsen"); }
}
