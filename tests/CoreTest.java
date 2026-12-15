import com.gustava.lumen.DriverProfile;
import com.gustava.lumen.Lamp;
import com.gustava.lumen.LuxnetDiscovery;
import com.gustava.lumen.LuxnetFrame;
import java.util.*;

public final class CoreTest {
    private static int assertions;
    static void check(boolean b,String description) {assertions++;if(!b)throw new AssertionError(description);}
    static void invalid(Runnable r) {try {r.run();throw new AssertionError("Expected invalid input");}catch(IllegalArgumentException expected){assertions++;}}
    public static void main(String[] args) {
        List<Lamp> lamps=new ArrayList<>();
        for(int i=0;i<1000;i++)lamps.add(new Lamp(String.format(Locale.ROOT,"02:00:00:00:%02X:%02X",i/256,i%256),"Lamp "+i,"Section "+i%10));
        check(Lamp.select(lamps,null).size()==1000,"All lamps");
        check(Lamp.select(lamps,"Section 5").size()==100,"Section isolation");
        check(Lamp.select(lamps,"missing").isEmpty(),"Unknown section");
        check(Lamp.select(lamps,"Section 5").stream().allMatch(l->l.section.equals("Section 5")),"No leakage between sections");
        lamps.add(lamps.get(0));check(Lamp.select(lamps,null).size()==1000,"Deduplication");
        check(DriverProfile.isCandidate("LightSen"),"Name matching");
        check(DriverProfile.isCandidate(" lightsen-001 "),"Case-insensitive detection");
        check(!DriverProfile.isCandidate("Speaker")&&!DriverProfile.isCandidate(null),"Foreign devices excluded");
        check(LuxnetDiscovery.classify("LightSen")==LuxnetDiscovery.Role.SENSOR,"Truncated sensor");
        check(LuxnetDiscovery.classify("LightSensor")==LuxnetDiscovery.Role.SENSOR,"Full sensor");
        for(String name:new String[]{"LightMesh","LightMes","LightMini220","LightMini","LightMi","LuxnetMini220","LuxnetM","Light"})check(LuxnetDiscovery.controller(LuxnetDiscovery.classify(name)),"Controller "+name);
        check(!LuxnetDiscovery.controller(LuxnetDiscovery.classify("LightSensor")),"Sensor excluded from control");
        check(LuxnetDiscovery.classify("HONOR Band")==LuxnetDiscovery.Role.UNKNOWN,"Foreign excluded");
        byte[] frame=new byte[14];frame[0]=4;frame[1]=0x3e;check(LuxnetDiscovery.observedFrame(frame),"Known advertisement hint");
        check(!LuxnetDiscovery.observedFrame(new byte[14]),"Reject unrelated manufacturer frame");
        check(!LuxnetDiscovery.observedFrame(null),"Missing manufacturer frame");
        LuxnetFrame f=LuxnetFrame.decode(DriverProfile.parseHex("04 3E 01 F5 0A 00 01 3F E2 79 10 05 03 1B"));
        check(f!=null&&f.candidateId==718081L,"Observed LE32 ID");
        check(f.field6==1&&f.field7==63&&f.field24==1079778,"Observed unknown fields");
        check(f.candidateVersion().equals("3.27 (5)"),"Firmware hypothesis layout");
        check(LuxnetFrame.decode(new byte[13])==null&&LuxnetFrame.decode(null)==null,"Reject invalid lengths");
        LuxnetFrame.Observation o=new LuxnetFrame.Observation();
        o.add(f,1000);
        o.add(LuxnetFrame.decode(DriverProfile.parseHex("04 3E 01 F5 0A 00 01 3F F6 79 10 05 03 1B")),21000);
        check(o.delta()==20&&o.elapsedMs()==20000&&o.report().contains("1.000 units/s"),"Time correlated delta");
        o.add(f,22000);check(o.delta()==0&&o.elapsedMs()==0,"Reset after counter decrease");
        o.add(LuxnetFrame.decode(DriverProfile.parseHex("04 3E 02 F5 0A 00 01 3F 12 7A 10 05 03 1B")),23000);
        check(o.delta()==0&&o.latest().candidateId==718082L,"Never compare different IDs");
        DriverProfile p=new DriverProfile("fff0","fff1","01 ab","00 AB");
        check(p.matches(DriverProfile.uuid("FFF0"),DriverProfile.uuid("fff1")),"Exact UUID match");
        check(!p.matches(DriverProfile.uuid("fff0"),DriverProfile.uuid("fff2")),"Wrong characteristic rejected");
        check(DriverProfile.hex(p.command(true)).equals("01 AB"),"ON encoding");
        check(DriverProfile.hex(p.command(false)).equals("00 AB"),"OFF encoding");
        byte[] copy=p.command(true);copy[0]=0;check(p.command(true)[0]==1,"Command immutable");
        invalid(()->DriverProfile.parseHex(""));invalid(()->DriverProfile.parseHex("A"));invalid(()->DriverProfile.parseHex("ZZ"));
        invalid(()->DriverProfile.parseHex("AA".repeat(21)));invalid(()->DriverProfile.uuid("1-2-3-4-5"));
        invalid(()->new DriverProfile("fff0","fff1","01","01"));
        System.out.println("PASS: "+assertions+" assertions; 1000-device catalog simulation.");
    }
}
