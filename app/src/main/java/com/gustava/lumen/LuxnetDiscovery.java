package com.gustava.lumen;

import java.util.Locale;

/** Classifies advertised names; this is discovery, not proof of a command protocol. */
public final class LuxnetDiscovery {
    public enum Role { CONTROLLER, SENSOR, OTHER_LUXNET, UNKNOWN }
    private LuxnetDiscovery() {}
    public static Role classify(String name) {
        if(name==null)return Role.UNKNOWN;
        String n=name.trim().toLowerCase(Locale.ROOT);
        if(n.startsWith("lightsen"))return Role.SENSOR;
        if(n.equals("light")||n.startsWith("lightmesh")||n.equals("lightmes")||
           n.startsWith("lightmini")||n.equals("lightmi")||n.startsWith("luxnetmini")||n.equals("luxnetm"))
            return Role.CONTROLLER;
        if(n.startsWith("luxnet")||n.startsWith("scout")||n.startsWith("pc gate")||
           n.startsWith("interface unit")||n.startsWith("light"))return Role.OTHER_LUXNET;
        return Role.UNKNOWN;
    }
    /** The observed manufacturer frame is a hint only: 0x0059 is not exclusive to Luxnet. */
    public static boolean observedFrame(byte[] manufacturerData) {
        return manufacturerData!=null&&manufacturerData.length==14&&
            (manufacturerData[0]&255)==4&&(manufacturerData[1]&255)==0x3e;
    }
    public static boolean controller(Role role){return role==Role.CONTROLLER;}
    public static String label(Role role){
        switch(role){
            case CONTROLLER:return "Кандидат: контроллер светильника";
            case SENSOR:return "LightSensor — датчик (не лампа)";
            case OTHER_LUXNET:return "Кандидат: другое устройство Luxnet";
            default:return "Тип не определён";
        }
    }
}
