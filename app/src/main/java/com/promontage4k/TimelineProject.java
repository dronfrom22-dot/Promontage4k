package com.promontage4k;

import android.net.Uri;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Timeline data model. All timeline positions are milliseconds on the project clock.
 * Source in/out points are milliseconds in the referenced media.
 *
 * This class deliberately contains no Android Views: editing operations can be tested
 * independently of the tablet UI and are shared by preview and export code.
 */
public final class TimelineProject {
    public enum TrackType { VIDEO, AUDIO, TITLE, EFFECT }
    public enum TransitionType { NONE, CROSS_FADE, DIP_TO_BLACK, WIPE_LEFT }
    public enum FilterType { NONE, WARM, COOL, MONOCHROME, SEPIA, VIGNETTE }

    public static final class Track {
        public final long id;
        public final TrackType type;
        public String name;
        public boolean enabled = true;
        public float gain = 1.0f;
        public final ArrayList<Clip> clips = new ArrayList<>();
        private Track(long id, TrackType type, String name) {
            this.id=id; this.type=type; this.name=name;
        }
    }

    public static final class Clip {
        public final long id;
        public Uri source;
        public long sourceInMs;
        public long sourceOutMs;
        public long timelineStartMs;
        public float gain = 1.0f;
        public boolean muted;
        public TransitionType transitionIn = TransitionType.NONE;
        public long transitionDurationMs;
        public FilterType filter = FilterType.NONE;
        public final ArrayList<Title> titles = new ArrayList<>();
        private Clip(long id, Uri source, long in, long out, long start) {
            this.id=id; this.source=source; sourceInMs=in; sourceOutMs=out; timelineStartMs=start;
        }
        public long durationMs() { return Math.max(0, sourceOutMs-sourceInMs); }
        public long timelineEndMs() { return timelineStartMs+durationMs(); }
        public boolean contains(long projectMs) {
            return projectMs>=timelineStartMs && projectMs<timelineEndMs();
        }
        public long sourceTimeAt(long projectMs) {
            if (!contains(projectMs)) throw new IllegalArgumentException("Time outside clip");
            return sourceInMs+(projectMs-timelineStartMs);
        }
    }

    public static final class Title {
        public String text;
        public long startOffsetMs;
        public long durationMs;
        public int argb;
        public float sizeSp;
        public float normalizedX=0.5f, normalizedY=0.5f;
        public Title(String text,long start,long duration,int color,float size) {
            this.text=text; startOffsetMs=start; durationMs=duration; argb=color; sizeSp=size;
        }
    }

    private long nextId=1;
    private final ArrayList<Track> tracks=new ArrayList<>();
    private long revision=0;

    public TimelineProject() {
        addTrack(TrackType.VIDEO,"Video 1");
        addTrack(TrackType.AUDIO,"Audio 1");
    }
    public synchronized long revision() { return revision; }
    public synchronized List<Track> tracks() { return Collections.unmodifiableList(new ArrayList<>(tracks)); }
    public synchronized Track addTrack(TrackType type,String name) {
        Track t=new Track(nextId++,type,name==null?type.name():name);
        tracks.add(t); revision++; return t;
    }
    public synchronized Clip addClip(long trackId,Uri source,long sourceDurationMs,long atMs) {
        Track t=requireTrack(trackId);
        if(t.type!=TrackType.VIDEO && t.type!=TrackType.AUDIO)
            throw new IllegalArgumentException("Media clips require audio or video track");
        if(source==null || sourceDurationMs<=0 || atMs<0) throw new IllegalArgumentException("Invalid clip");
        Clip c=new Clip(nextId++,source,0,sourceDurationMs,atMs);
        t.clips.add(c); sort(t); revision++; return c;
    }
    public synchronized void trim(long clipId,long inMs,long outMs) {
        Clip c=requireClip(clipId);
        if(inMs<0 || outMs<=inMs) throw new IllegalArgumentException("OUT must be after IN");
        c.sourceInMs=inMs; c.sourceOutMs=outMs; revision++;
    }
    public synchronized Clip split(long clipId,long projectTimeMs) {
        Track t=findTrackForClip(clipId); Clip left=findClip(t,clipId);
        long sourceCut=left.sourceTimeAt(projectTimeMs);
        if(sourceCut<=left.sourceInMs || sourceCut>=left.sourceOutMs)
            throw new IllegalArgumentException("Split must be inside clip");
        long oldOut=left.sourceOutMs;
        Clip right=new Clip(nextId++,left.source,left.sourceInMs==sourceCut?sourceCut:sourceCut,oldOut,projectTimeMs);
        right.gain=left.gain; right.muted=left.muted; right.filter=left.filter;
        right.transitionIn=left.transitionIn; right.transitionDurationMs=left.transitionDurationMs;
        left.sourceOutMs=sourceCut;
        for(Title title:left.titles) if(title.startOffsetMs+title.durationMs>projectTimeMs-left.timelineStartMs)
            right.titles.add(title);
        t.clips.add(right); sort(t); revision++; return right;
    }
    public synchronized void move(long clipId,long newStartMs) {
        if(newStartMs<0) throw new IllegalArgumentException("Negative timeline position");
        Track t=findTrackForClip(clipId); findClip(t,clipId).timelineStartMs=newStartMs;
        sort(t); revision++;
    }
    public synchronized void remove(long clipId) {
        Track t=findTrackForClip(clipId); t.clips.remove(findClip(t,clipId)); revision++;
    }
    public synchronized void setGain(long clipId,float gain) {
        if(Float.isNaN(gain)||gain<0||gain>4) throw new IllegalArgumentException("Gain must be 0..4");
        findClip(findTrackForClip(clipId),clipId).gain=gain; revision++;
    }
    public synchronized void setMute(long clipId,boolean muted) {
        findClip(findTrackForClip(clipId),clipId).muted=muted; revision++;
    }
    public synchronized void setTransition(long clipId,TransitionType type,long durationMs) {
        if(durationMs<0 || durationMs>10000) throw new IllegalArgumentException("Transition duration 0..10000ms");
        Clip c=findClip(findTrackForClip(clipId),clipId);
        if(durationMs>c.durationMs()) throw new IllegalArgumentException("Transition longer than clip");
        c.transitionIn=type; c.transitionDurationMs=durationMs; revision++;
    }
    public synchronized void setFilter(long clipId,FilterType filter) {
        findClip(findTrackForClip(clipId),clipId).filter=filter; revision++;
    }
    public synchronized void addTitle(long clipId,Title title) {
        Clip c=findClip(findTrackForClip(clipId),clipId);
        if(title==null || title.startOffsetMs<0 || title.durationMs<=0 ||
           title.startOffsetMs+title.durationMs>c.durationMs())
            throw new IllegalArgumentException("Title must fit inside clip");
        c.titles.add(title); revision++;
    }
    public synchronized long durationMs() {
        long end=0;
        for(Track t:tracks) if(t.enabled) for(Clip c:t.clips) end=Math.max(end,c.timelineEndMs());
        return end;
    }
    public synchronized List<Clip> clipsAt(long projectMs,TrackType type) {
        ArrayList<Clip> result=new ArrayList<>();
        for(Track t:tracks) if(t.enabled&&t.type==type)
            for(Clip c:t.clips) if(c.contains(projectMs)) result.add(c);
        result.sort(Comparator.comparingLong(c->c.timelineStartMs));
        return result;
    }
    public synchronized float audioGainAt(Clip clip,long projectMs) {
        if(clip==null||clip.muted) return 0f;
        Track t=findTrackForClip(clip.id);
        return Math.max(0f,Math.min(4f,clip.gain*t.gain));
    }
    private Track requireTrack(long id) {
        for(Track t:tracks) if(t.id==id)return t;
        throw new IllegalArgumentException("Unknown track "+id);
    }
    private Track findTrackForClip(long id) {
        for(Track t:tracks) for(Clip c:t.clips) if(c.id==id)return t;
        throw new IllegalArgumentException("Unknown clip "+id);
    }
    private Clip requireClip(long id) { return findClip(findTrackForClip(id),id); }
    private Clip findClip(Track t,long id) {
        for(Clip c:t.clips) if(c.id==id)return c;
        throw new IllegalArgumentException("Unknown clip "+id);
    }
    private void sort(Track t) {
        t.clips.sort(Comparator.comparingLong(c->c.timelineStartMs));
    }
}
