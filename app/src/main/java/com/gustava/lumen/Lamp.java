package com.gustava.lumen;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

public final class Lamp {
    public final String address;
    public String label, section;
    public String role="UNKNOWN";
    public Lamp(String address, String label, String section) {
        this.address = address.toUpperCase(Locale.ROOT); this.label=label; this.section=section;
    }
    public static List<Lamp> select(Collection<Lamp> lamps, String section) {
        LinkedHashMap<String,Lamp> out = new LinkedHashMap<>();
        for (Lamp l : lamps) if (section == null || section.equals(l.section)) out.put(l.address,l);
        return new ArrayList<>(out.values());
    }
}
