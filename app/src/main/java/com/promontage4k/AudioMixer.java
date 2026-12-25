package com.promontage4k;

import java.util.List;

/** Deterministic PCM mixer used by the export pipeline. Samples are signed 16-bit interleaved PCM. */
public final class AudioMixer {
    private AudioMixer() {}

    public static final class PcmTrack {
        public final short[] samples;
        public final int channels;
        public final int sampleRate;
        public final long timelineStartFrame;
        public final float gain;
        public final boolean muted;
        public final long fadeInFrames, fadeOutFrames;
        public PcmTrack(short[] samples,int channels,int sampleRate,long start,float gain,
                        boolean muted,long fadeInFrames,long fadeOutFrames) {
            if(samples==null||channels<1||channels>8||sampleRate<8000||gain<0||gain>4||
               samples.length%channels!=0||start<0||fadeInFrames<0||fadeOutFrames<0)
                throw new IllegalArgumentException("Invalid PCM track");
            this.samples=samples;this.channels=channels;this.sampleRate=sampleRate;
            this.timelineStartFrame=start;this.gain=gain;this.muted=muted;
            this.fadeInFrames=fadeInFrames;this.fadeOutFrames=fadeOutFrames;
        }
        public long frames(){return samples.length/channels;}
    }

    /**
     * Mixes tracks to a requested output range. Each input must already be decoded and
     * resampled to the output sample rate/channel layout. Gain ramps are applied per frame.
     * The float accumulator prevents intermediate 16-bit clipping; a soft limiter protects
     * the final output from hard clipping when several tracks overlap.
     */
    public static short[] mix(List<PcmTrack> tracks,int outputChannels,int outputRate,
                              long startFrame,int frameCount) {
        if(tracks==null||outputChannels<1||outputChannels>8||outputRate<8000||
           startFrame<0||frameCount<0) throw new IllegalArgumentException("Invalid mix range");
        float[] accum=new float[Math.multiplyExact(frameCount,outputChannels)];
        for(PcmTrack track:tracks) {
            if(track.muted||track.sampleRate!=outputRate||track.channels!=outputChannels) continue;
            long from=Math.max(startFrame,track.timelineStartFrame);
            long to=Math.min(startFrame+frameCount,track.timelineStartFrame+track.frames());
            for(long frame=from;frame<to;frame++) {
                long local=frame-track.timelineStartFrame;
                float envelope=track.gain;
                if(track.fadeInFrames>0&&local<track.fadeInFrames)
                    envelope*=Math.max(0f,(float)local/track.fadeInFrames);
                long remaining=track.frames()-local;
                if(track.fadeOutFrames>0&&remaining<track.fadeOutFrames)
                    envelope*=Math.max(0f,(float)remaining/track.fadeOutFrames);
                int dst=(int)(frame-startFrame)*outputChannels;
                int src=(int)local*outputChannels;
                for(int ch=0;ch<outputChannels;ch++)
                    accum[dst+ch]+=(track.samples[src+ch]/32768f)*envelope;
            }
        }
        short[] output=new short[accum.length];
        for(int i=0;i<accum.length;i++) {
            float x=accum[i];
            // Smooth saturation: preserve quiet material while limiting summed peaks.
            float y=(float)(x/(1.0+Math.abs(x)*0.18));
            y=Math.max(-1f,Math.min(1f,y));
            output[i]=(short)Math.round(y*32767f);
        }
        return output;
    }
}
