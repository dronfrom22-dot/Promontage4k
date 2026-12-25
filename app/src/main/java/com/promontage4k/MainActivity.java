package com.promontage4k;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.os.Handler;
import java.nio.ByteBuffer;
import java.util.ArrayList;

public class MainActivity extends Activity {
    private final ArrayList<Uri> clips = new ArrayList<>();
    private Uri music;
    private int selected = -1;
    private LinearLayout tracks, videoLane;
    private VideoView preview;
    private TextView status, audioStatus;
    private static final int PICK_VIDEO=41, PICK_AUDIO=42, SAVE_VIDEO=43;

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().getDecorView().setSystemUiVisibility(5894|1024|512);
        LinearLayout root=new LinearLayout(this); root.setOrientation(1);
        root.setPadding(12,8,12,8); root.setBackgroundColor(0xff111722); setContentView(root);
        TextView title=new TextView(this); title.setText("ProMontage 4K  •  VIDEO EDITOR");
        title.setTextColor(-1); title.setTextSize(21); title.setPadding(5,5,5,10); root.addView(title);
        LinearLayout bar=new LinearLayout(this); bar.setGravity(Gravity.CENTER_VERTICAL); root.addView(bar);
        addButton(bar,"＋ Видео",v->pick(PICK_VIDEO,"video/*"));
        addButton(bar,"♫ Музыка",v->pick(PICK_AUDIO,"audio/*"));
        addButton(bar,"▶",v->{if(preview!=null) preview.start();});
        addButton(bar,"Ⅱ",v->{if(preview!=null) preview.pause();});
        addButton(bar,"Удалить",v->removeClip());
        addButton(bar,"←",v->moveClip(-1));
        addButton(bar,"→",v->moveClip(1));
        status=new TextView(this); status.setTextColor(0xffd5deeb); status.setText("  Готово");
        bar.addView(status,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout work=new LinearLayout(this); LinearLayout.LayoutParams workP=new LinearLayout.LayoutParams(-1,0,1);
        workP.topMargin=8; root.addView(work,workP);
        preview=new VideoView(this); preview.setBackgroundColor(0xff05070a);
        work.addView(preview,new LinearLayout.LayoutParams(0,-1,1.35f));
        TextView info=new TextView(this); info.setText("ПРЕДПРОСМОТР\n\nВыберите клип на таймлайне.\n\nПеремещение клипов: ← / →\nУдаление: кнопка «Удалить»");
        info.setTextColor(0xffdce5f2); info.setGravity(Gravity.CENTER); info.setTextSize(16);
        work.addView(info,new LinearLayout.LayoutParams(0,-1,1));
        TextView label=new TextView(this); label.setText("МНОГОДОРОЖЕЧНЫЙ ТАЙМЛАЙН");
        label.setTextColor(0xff8fc8ff); label.setPadding(4,9,4,5); root.addView(label);
        HorizontalScrollView scroll=new HorizontalScrollView(this); scroll.setBackgroundColor(0xff252d3b);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,150));
        tracks=new LinearLayout(this); tracks.setOrientation(1); tracks.setPadding(8,5,8,5); scroll.addView(tracks);
        drawTracks();
        Button export=new Button(this); export.setText("Экспорт выбранного видео → MP4");
        export.setOnClickListener(v->exportDialog()); root.addView(export);
        TextView note=new TextView(this); note.setText("MVP: импорт, предпросмотр, порядок клипов и MP4-копирование исходного ролика. Монтаж аудио/эффекты и 4K-рендер ещё не реализованы.");
        note.setTextColor(0xffaeb9ca); note.setTextSize(11); note.setPadding(4,3,4,0); root.addView(note);
    }
    private void addButton(LinearLayout bar,String t,View.OnClickListener l) {
        Button b=new Button(this); b.setText(t); b.setTextSize(11); b.setOnClickListener(l); bar.addView(b);
    }
    private void pick(int code,String type) {
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT); i.setType(type); i.addCategory(Intent.CATEGORY_OPENABLE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i,code);
    }
    @Override protected void onActivityResult(int req,int res,Intent data) {
        super.onActivityResult(req,res,data);
        if(res!=RESULT_OK||data==null||data.getData()==null)return;
        Uri u=data.getData();
        try {getContentResolver().takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}
        if(req==PICK_VIDEO){clips.add(u);selected=clips.size()-1;playSelected();drawTracks();}
        if(req==PICK_AUDIO){music=u;audioStatus=null;drawTracks();}
        if(req==SAVE_VIDEO)copyMp4(u);
    }
    private void playSelected(){
        if(selected<0||selected>=clips.size())return;
        preview.setVideoURI(clips.get(selected));
        preview.setOnPreparedListener(MediaPlayer::start);
        status.setText("  Клип "+(selected+1)+" / "+clips.size());
    }
    private void removeClip(){if(selected>=0&&selected<clips.size()){clips.remove(selected);selected=clips.isEmpty()?-1:Math.min(selected,clips.size()-1);drawTracks();if(selected>=0)playSelected();else{preview.stopPlayback();status.setText("  Таймлайн пуст");}}}
    private void moveClip(int d){int n=selected+d;if(selected<0||n<0||n>=clips.size())return;Uri u=clips.remove(selected);clips.add(n,u);selected=n;drawTracks();playSelected();}
    private void drawTracks(){
        tracks.removeAllViews();
        TextView vh=new TextView(this);vh.setText("ВИДЕО 1");vh.setTextColor(0xff8fc8ff);tracks.addView(vh);
        videoLane=new LinearLayout(this);videoLane.setOrientation(0);tracks.addView(videoLane);
        for(int i=0;i<clips.size();i++){final int ix=i;TextView c=new TextView(this);c.setText((i==selected?"▶ ":"")+"Клип "+(i+1));c.setTextColor(-1);c.setGravity(Gravity.CENTER);c.setPadding(16,14,16,14);c.setBackgroundColor(i==selected?0xff167da7:0xff31516b);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(150,55);p.setMargins(3,3,3,3);videoLane.addView(c,p);c.setOnClickListener(v->{selected=ix;drawTracks();playSelected();});}
        TextView ah=new TextView(this);ah.setText("АУДИО 1   "+(music==null?"(добавьте музыку)":"Музыкальный файл добавлен — аудиомикширование пока не включено"));ah.setTextColor(0xff9ee0b0);ah.setPadding(2,12,2,5);tracks.addView(ah);
    }
    private void exportDialog(){
        if(selected<0||selected>=clips.size()){status.setText("  Сначала выберите видео");return;}
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("video/mp4");i.putExtra(Intent.EXTRA_TITLE,"ProMontage4K-export.mp4");startActivityForResult(i,SAVE_VIDEO);
    }
    private void copyMp4(Uri dest){
        final Uri source=clips.get(selected); status.setText("  Экспорт...");
        new Thread(()->{
            MediaExtractor ex=new MediaExtractor();MediaMuxer mux=null;
            try{
                ex.setDataSource(this,source,null);
                mux=new MediaMuxer(getContentResolver().openFileDescriptor(dest,"w").getFileDescriptor(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                int[] map=new int[ex.getTrackCount()];java.util.Arrays.fill(map,-1);
                for(int i=0;i<ex.getTrackCount();i++){MediaFormat f=ex.getTrackFormat(i);String mime=f.getString(MediaFormat.KEY_MIME);if(mime!=null&&(mime.startsWith("video/")||mime.startsWith("audio/")))map[i]=mux.addTrack(f);}
                mux.start();ByteBuffer buf=ByteBuffer.allocate(2*1024*1024);android.media.MediaCodec.BufferInfo bi=new android.media.MediaCodec.BufferInfo();
                for(int i=0;i<map.length;i++)if(map[i]>=0){ex.selectTrack(i);ex.seekTo(0,MediaExtractor.SEEK_TO_CLOSEST_SYNC);while(true){buf.clear();int size=ex.readSampleData(buf,0);if(size<0)break;bi.offset=0;bi.size=size;bi.presentationTimeUs=ex.getSampleTime();bi.flags=ex.getSampleFlags();mux.writeSampleData(map[i],buf,bi);ex.advance();}ex.unselectTrack(i);}
                mux.stop();runOnUiThread(()->status.setText("  MP4 сохранён (исходное качество)"));
            }catch(Exception e){runOnUiThread(()->status.setText("  Ошибка экспорта: "+e.getMessage()));}
            finally{try{ex.release();}catch(Exception ignored){}if(mux!=null)try{mux.release();}catch(Exception ignored){}}
        }).start();
    }
}