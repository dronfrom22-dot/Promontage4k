package com.promontage4k;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Audio-waveform matching for automatically ordering video excerpts against a reference song.
 * It decodes the first audio stream and builds a 100 ms RMS envelope. Matching uses normalized
 * correlation, which is more tolerant of gain changes and lossy encoding than raw-sample matching.
 */
public final class AudioSyncEngine {
    private static final int WINDOW_MS = 100;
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
        ByteArrayOutputStream pcm = new ByteArrayOutputStream();
        int sampleRate = 0, channels = 0, encoding = 2;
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
                        ByteBuffer b=decoder.getInputBuffer(in);
                        if(b==null) continue;
                        b.clear();
                        int size=extractor.readSampleData(b,0);
                        if(size<0) {
                            decoder.queueInputBuffer(in,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone=true;
                        } else {
                            decoder.queueInputBuffer(in,0,size,extractor.getSampleTime(),extractor.getSampleFlags());
                            extractor.advance();
                        }
                    }
                }
                int out=decoder.dequeueOutputBuffer(info,10000);
                if(out==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of=decoder.getOutputFormat();
                    if(of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sampleRate=of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    if(of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels=of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    if(of.containsKey(MediaFormat.KEY_PCM_ENCODING)) encoding=of.getInteger(MediaFormat.KEY_PCM_ENCODING);
                } else if(out>=0) {
                    ByteBuffer b=decoder.getOutputBuffer(out);
                    if(b!=null && info.size>0) {
                        b.position(info.offset); b.limit(info.offset+info.size);
                        byte[] chunk=new byte[b.remaining()]; b.get(chunk); pcm.write(chunk);
                    }
                    if((info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0) outputDone=true;
                    decoder.releaseOutputBuffer(out,false);
                }
            }
            if(sampleRate<=0 || channels<=0) throw new IllegalStateException("Невідомий формат аудіо");
            return makeEnvelope(pcm.toByteArray(),channels,sampleRate,encoding);
        } finally {
            if(decoder!=null) {
                try { decoder.stop(); } catch(Exception ignored) {}
                try { decoder.release(); } catch(Exception ignored) {}
            }
            extractor.release();
        }
    }

    private static float[] makeEnvelope(byte[] bytes,int channels,int rate,int encoding) {
        int bytesPerSample = encoding==4 ? 4 : 2; // PCM_FLOAT or PCM_16BIT
        int frameBytes=channels*bytesPerSample;
        int frames=bytes.length/frameBytes;
        int bucketFrames=Math.max(1,rate*WINDOW_MS/1000);
        float[] result=new float[(frames+bucketFrames-1)/bucketFrames];
        ByteBuffer b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        for(int frame=0;frame<frames;frame++) {
            double mono=0;
            for(int ch=0;ch<channels;ch++) {
                float v;
                if(encoding==4) v=b.getFloat();
                else v=b.getShort()/32768f;
                mono+=v;
            }
            mono/=channels;
            int bucket=frame/bucketFrames;
            result[bucket]+=(float)(mono*mono);
        }
        for(int i=0;i<result.length;i++) {
            int count=Math.min(bucketFrames,frames-i*bucketFrames);
            result[i]=(float)Math.sqrt(result[i]/Math.max(1,count));
        }
        return result;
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
        if(bestAt<0) return new Match(clipIndex,-1,0f);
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