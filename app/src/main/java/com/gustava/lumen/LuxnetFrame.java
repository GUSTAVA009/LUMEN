package com.gustava.lumen;

import java.util.Locale;

/** Empirical layout of the observed 14-byte payload under company identifier 0x0059.
 * Field positions are measured; semantic labels remain hypotheses, not a command protocol.
 */
public final class LuxnetFrame {
    public final long candidateId;
    public final int field6, field7, field24, tail0, tail1, tail2;
    private LuxnetFrame(byte[] d){
        candidateId=(long)u(d,2)+((long)u(d,3)<<8)+((long)u(d,4)<<16)+((long)u(d,5)<<24);
        field6=u(d,6);field7=u(d,7);
        field24=u(d,8)+(u(d,9)<<8)+(u(d,10)<<16);
        tail0=u(d,11);tail1=u(d,12);tail2=u(d,13);
    }
    private static int u(byte[] d,int i){return d[i]&255;}
    public static LuxnetFrame decode(byte[] payload){
        if(!LuxnetDiscovery.observedFrame(payload))return null;
        return new LuxnetFrame(payload);
    }
    public String candidateVersion(){return tail1+"."+tail2+" ("+tail0+")";}
    public String summary(){return "ID? "+candidateId+" | FW? "+candidateVersion();}
    public String details(){
        return String.format(Locale.ROOT,"Candidate factory ID (LE32): %d%nUnknown byte 6: %02X%nUnknown byte 7: %02X (%d)%nUnknown field 8..10 (LE24): %d%nTail bytes: %02X %02X %02X%nCandidate firmware: %s%n",candidateId,field6,field7,field7,field24,tail0,tail1,tail2,candidateVersion());
    }
    /** Compare only the same address AND candidate ID, never infer a device identity from a guessed ID. */
    public static final class Observation {
        private LuxnetFrame first,last;
        private long firstMs,lastMs;
        private int samples;
        public void add(LuxnetFrame frame,long ms){
            if(frame==null)return;
            if(first==null||last.candidateId!=frame.candidateId||ms<lastMs||
                frame.field24<last.field24||frame.tail0!=last.tail0||frame.tail1!=last.tail1||frame.tail2!=last.tail2){
                first=frame;firstMs=ms;samples=0;
            }
            last=frame;lastMs=ms;if(samples<Integer.MAX_VALUE)samples++;
        }
        public LuxnetFrame latest(){return last;}
        public long elapsedMs(){return first==null?0:lastMs-firstMs;}
        public int delta(){return first==null?0:last.field24-first.field24;}
        public String report(){
            if(last==null)return "";
            long elapsed=elapsedMs();
            String rate=elapsed>=5000?String.format(Locale.ROOT,"%.3f units/s",delta()*1000.0/elapsed):"insufficient elapsed time";
            return last.details()+"Samples: "+samples+"\nElapsed ms: "+elapsed+"\nLE24 delta: "+delta()+"\nLE24 observed rate: "+rate+"\nNote: ID, firmware and counter meanings are unverified. No ON/OFF data.\n";
        }
    }
}
