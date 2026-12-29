package dev.purv.recording;
import java.util.Arrays;
public class OpusEncoder {
    private native byte[] pack(short[] pcm, int n);
    private native short[] unpack(byte[] data, int n);
    public static void main(String[] args) {
        System.loadLibrary("purv");
        var codec = new OpusEncoder();
        if ("1".equals(System.getenv("STRESS"))) {
            short[] frame = new short[480000];
            long size = 0;
            for (int i=0; i<240; ++i) {
                for (int k=0; k<frame.length; ++k)
                    frame[k] = (short)(12000 * Math.sin((0.05 + i*0.001)*k));
                byte[] data = codec.pack(frame,frame.length);
                size += data.length;
                assert codec.unpack(data,frame.length).length == frame.length;
            }
            System.out.println("240 synthetic 30-second chunks passed, bytes=" + size);
        }
        for (int n : new int[]{1,319,320,321,16001,479999,480000}) {
            short[] input = new short[n];
            for(int i=0;i<n;i++) input[i]=(short)(14000*Math.sin(i*0.11));
            byte[] encoded=codec.pack(input,n);
            short[] output=codec.unpack(encoded,n);
            assert output.length==n;
            assert codec.unpack(Arrays.copyOf(encoded,encoded.length-1),n)==null;
            if(n>16000) {
                double power=0;
                for(short s:output) power+=(double)s*s;
                assert power/n>1000000;
            }
            System.out.println(n+" samples -> "+encoded.length+" bytes");
        }
    }
}
