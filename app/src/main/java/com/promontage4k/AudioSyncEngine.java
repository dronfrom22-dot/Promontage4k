package com.promontage4k;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Low-memory audio fingerprint matching.
 * Decoded PCM is reduced to a 100 ms RMS envelope as buffers arrive; raw PCM is never
 * accumulated in memory. Match offsets are relative to the reference song.
 */
public final class AudioSyncEngine {
    private static final int WINDOW_MS = 100;
    private static final float MIN_CONFIDENCE = 0.30f;
    private AudioSyncEngine() {}

    public static final class Match {
        public final int clipIndex;
        public final long offsetMs;
        public final float confidence;
        Match(int index, long offset, float score) {
            clipIndex=index; offsetMs=offset; confidence=score;
        }
    }

    public static float[] decodeEnvelope(Context context, Uri uri) throws Exception {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec decoder = null;
        ArrayList<Float> buckets = new ArrayList<>();
        int sampleRate = 0, channels = 0, encoding = 2;
        long bucketFrames = 0, framesInBucket = 0;
        double bucketEnergy = 0;
        boolean inputDone = false, outputDone = false;
        try {
            extractor.setDataSource(context, uri, null);
            int audioTrack = -1;
            for (int i=0;i<extractor.getTrackCount();i++) {
                MediaFormat f=extractor.getTrackFormat(i);
                String mime=f.getString(MediaFormat.KEY_MIME);
                if (mime!=null && mime.startsWith("audio/")) { audioTrack=i; break; }
            }
            if (audioTrack<0) throw new IllegalArgumentException("Файл не містить аудіодоріжки");
            MediaFormat format=extractor.getTrackFormat(audioTrack);
            sampleRate=format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            channels=format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            bucketFrames=Math.max(1,sampleRate*WINDOW_MS/1000);
            String mime=format.getString(MediaFormat.KEY_MIME);
            extractor.selectTrack(audioTrack);
            decoder=MediaCodec.createDecoderByType(mime);
            decoder.configure(format,null,null,0);
            decoder.start();
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            while(!outputDone) {
                if(!inputDone) {
                    int in=decoder.dequeueInputBuffer(10000);
                    if(in>=0) {
                        ByteBuffer input=decoder.getInputBuffer(in);
                        if(input==null) {
                            decoder.queueInputBuffer(in,0,0,0,0);
                        } else {
                            input.clear();
                            int size=extractor.readSampleData(input,0);
                            if(size<0) {
                                decoder.queueInputBuffer(in,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                                inputDone=true;
                            } else {
                                decoder.queueInputBuffer(in,0,size,extractor.getSampleTime(),extractor.getSampleFlags());
                                extractor.advance();
                            }
                        }
                    }
                }
                int out=decoder.dequeueOutputBuffer(info,10000);
                if(out==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat decoded=decoder.getOutputFormat();
                    if(decoded.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sampleRate=decoded.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    if(decoded.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels=decoded.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    if(decoded.containsKey(MediaFormat.KEY_PCM_ENCODING)) encoding=decoded.getInteger(MediaFormat.KEY_PCM_ENCODING);
                    bucketFrames=Math.max(1,sampleRate*WINDOW_MS/1000);
                } else if(out>=0) {
                    ByteBuffer pcm=decoder.getOutputBuffer(out);
                    if(pcm!=null && info.size>0 && sampleRate>0 && channels>0) {
                        pcm.position(info.offset);
                        pcm.limit(info.offset+info.size);
                        pcm.order(ByteOrder.LITTLE_ENDIAN);
                        int bytesPerSample=encoding==4?4:2;
                        int frameBytes=channels*bytesPerSample;
                        int frames=pcm.remaining()/frameBytes;
                        for(int frame=0;frame<frames;frame++) {
                            double mono=0;
                            for(int ch=0;ch<channels;ch++) {
                                float value=encoding==4?pcm.getFloat():pcm.getShort()/32768f;
                                mono+=value;
                            }
                            mono/=channels;
                            bucketEnergy+=mono*mono;
                            framesInBucket++;
                            if(framesInBucket>=bucketFrames) {
                                buckets.add((float)Math.sqrt(bucketEnergy/framesInBucket));
                                bucketEnergy=0;
                                framesInBucket=0;
                            }
                        }
                    }
                    if((info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0) outputDone=true;
                    decoder.releaseOutputBuffer(out,false);
                }
            }
            if(framesInBucket>0) buckets.add((float)Math.sqrt(bucketEnergy/framesInBucket));
            float[] result=new float[buckets.size()];
            for(int i=0;i<result.length;i++) result[i]=buckets.get(i);
            if(result.length==0) throw new IllegalStateException("Не вдалося декодувати аудіо");
            return result;
        } finally {
            if(decoder!=null) {
                try { decoder.stop(); } catch(Exception ignored) {}
                try { decoder.release(); } catch(Exception ignored) {}
            }
            extractor.release();
        }
    }

    /** Finds the best position of the clip envelope inside the reference-song envelope. */
    public static Match findMatch(float[] reference,float[] clip,int clipIndex) {
        if(reference==null||clip==null||clip.length<30||reference.length<clip.length)
            return new Match(clipIndex,-1,0f);
        double clipMean=mean(clip), clipEnergy=0;
        for(float x:clip) { double d=x-clipMean; clipEnergy+=d*d; }
        if(clipEnergy<1e-10) return new Match(clipIndex,-1,0f);
        double best=-2; int bestAt=-1;
        double refSum=0,refSq=0;
        for(int i=0;i<clip.length;i++){refSum+=reference[i];refSq+=reference[i]*reference[i];}
        for(int at=0;at<=reference.length-clip.length;at++) {
            if(at>0) {
                double old=reference[at-1], add=reference[at+clip.length-1];
                refSum+=add-old; refSq+=add*add-old*old;
            }
            double m=refSum/clip.length;
            double variance=refSq-clip.length*m*m;
            if(variance<1e-10) continue;
            double dot=0;
            for(int j=0;j<clip.length;j++) dot+=(reference[at+j]-m)*(clip[j]-clipMean);
            double score=dot/Math.sqrt(variance*clipEnergy);
            if(score>best){best=score;bestAt=at;}
        }
        if(bestAt<0 || best<MIN_CONFIDENCE) return new Match(clipIndex,-1,(float)Math.max(0,best));
        return new Match(clipIndex,bestAt*WINDOW_MS,(float)Math.max(0,Math.min(1,best)));
    }

    public static List<Match> sortBySongPosition(float[] song,List<float[]> clips) {
        ArrayList<Match> matches=new ArrayList<>();
        for(int i=0;i<clips.size();i++) matches.add(findMatch(song,clips.get(i),i));
        Collections.sort(matches,new Comparator<Match>() {
            @Override public int compare(Match a,Match b) {
                if(a.offsetMs<0 && b.offsetMs>=0)return 1;
                if(b.offsetMs<0 && a.offsetMs>=0)return -1;
                return Long.compare(a.offsetMs,b.offsetMs);
            }
        });
        return matches;
    }
    private static double mean(float[] a) {
        double s=0; for(float v:a)s+=v; return s/a.length;
    }
}
