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
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;

@androidx.media3.common.util.UnstableApi
public class MainActivity extends Activity {
    private final ArrayList<Uri> clips = new ArrayList<>();
    private final ArrayList<Long> trimIn = new ArrayList<>();
    private final ArrayList<Long> trimOut = new ArrayList<>();
    private final ArrayList<Long> clipStartMs = new ArrayList<>();
    private Uri music;
    private final ArrayList<Uri> audioTracks = new ArrayList<>();
    private final ArrayList<MediaPlayer> audioPlayers = new ArrayList<>();
    private final ArrayList<Float> audioVolumes = new ArrayList<>();
    private final ArrayList<Boolean> audioMuted = new ArrayList<>();
    private TextView titleOverlay;
    private View filterOverlay;
    private String titleText = "";
    private float musicVolume = 0.75f;
    private int selected = -1;
    private int durationMs = 0;
    private LinearLayout tracks, videoLane, audioLane;
    private VideoView preview;
    private TextView status, trimLabel;
    private SeekBar seek;
    private Handler handler = new Handler(Looper.getMainLooper());
    private boolean updatingSeek = false;
    private static final int PICK_VIDEO=41, PICK_AUDIO=42, SAVE_VIDEO=43;

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().getDecorView().setSystemUiVisibility(5894|1024|512);
        LinearLayout root=new LinearLayout(this); root.setOrientation(1);
        root.setPadding(12,8,12,8); root.setBackgroundColor(0xff111722); setContentView(root);
        TextView title=new TextView(this); title.setText("ProMontage 4K  •  VIDEO EDITOR");
        title.setTextColor(-1); title.setTextSize(21); title.setPadding(5,5,5,10); root.addView(title);
        LinearLayout bar=new LinearLayout(this); bar.setGravity(Gravity.CENTER_VERTICAL); root.addView(bar);
        addButton(bar,"＋ Відео",v->pick(PICK_VIDEO,"video/*"));
        addButton(bar,"＋ Усі відео",v->pickAllVideos());
        addButton(bar,"♫ Додати аудіо",v->pick(PICK_AUDIO,"audio/*"));
        addButton(bar,"Мікшер",v->showAudioMixer());
        addButton(bar,"Автосинхр.",v->autoSyncBySong());
        addButton(bar,"✂ Розділити",v->splitClip());
        addButton(bar,"Титр",v->editTitle());
        addButton(bar,"Фільтр",v->chooseFilter());
        addButton(bar,"▶",v->{if(preview!=null){preview.start();syncAudioToVideo();}});
        addButton(bar,"Ⅱ",v->{if(preview!=null) preview.pause();stopAudio();});
        addButton(bar,"Удалить",v->removeClip());
        addButton(bar,"←",v->moveClip(-1));
        addButton(bar,"→",v->moveClip(1));
        status=new TextView(this); status.setTextColor(0xffd5deeb); status.setText("  Готово");
        bar.addView(status,new LinearLayout.LayoutParams(0,-2,1));

        FrameLayout previewFrame=new FrameLayout(this); previewFrame.setBackgroundColor(0xff05070a);
        preview=new VideoView(this); preview.setBackgroundColor(Color.TRANSPARENT); previewFrame.addView(preview,new FrameLayout.LayoutParams(-1,-1));
        filterOverlay=new View(this); filterOverlay.setBackgroundColor(Color.TRANSPARENT); previewFrame.addView(filterOverlay,new FrameLayout.LayoutParams(-1,-1));
        titleOverlay=new TextView(this); titleOverlay.setTextColor(Color.WHITE); titleOverlay.setTextSize(30); titleOverlay.setGravity(Gravity.CENTER); titleOverlay.setShadowLayer(5,2,2,Color.BLACK); previewFrame.addView(titleOverlay,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout.LayoutParams vp=new LinearLayout.LayoutParams(-1,0,1.15f); vp.topMargin=8; root.addView(previewFrame,vp);
        seek=new SeekBar(this); root.addView(seek,new LinearLayout.LayoutParams(-1,-2));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar s,int p,boolean user){if(user&&preview!=null)preview.seekTo(p);}
            public void onStartTrackingTouch(SeekBar s){}
            public void onStopTrackingTouch(SeekBar s){}
        });
        LinearLayout trimBar=new LinearLayout(this); trimBar.setGravity(Gravity.CENTER);
        root.addView(trimBar);
        addButton(trimBar,"Установить IN",v->markIn());
        addButton(trimBar,"Установить OUT",v->markOut());
        addButton(trimBar,"Сбросить",v->resetTrim());
        trimLabel=new TextView(this); trimLabel.setTextColor(0xff9ee0b0);
        trimLabel.setPadding(8,3,8,5); root.addView(trimLabel); updateTrimLabel();

        TextView label=new TextView(this); label.setText("МНОГОДОРОЖЕЧНЫЙ ТАЙМЛАЙН");
        label.setTextColor(0xff8fc8ff); label.setPadding(4,5,4,4); root.addView(label);
        HorizontalScrollView scroll=new HorizontalScrollView(this); scroll.setBackgroundColor(0xff252d3b);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,105));
        tracks=new LinearLayout(this); tracks.setOrientation(1); tracks.setPadding(8,5,8,5); scroll.addView(tracks);
        drawTracks();
        Button export=new Button(this); export.setText("Экспорт выбранного фрагмента → MP4");
        export.setOnClickListener(v->exportDialog()); root.addView(export);
        TextView note=new TextView(this); note.setText("Експорт: послідовний H.264/AAC монтаж 4K із доданими аудіодоріжками. Автосинхронізація шукає звукові збіги й розставляє кліпи на часовій шкалі пісні; якщо фрагменти перекриваються, вони послідовно зсуваються. Титри й фільтри — лише предпрослуховування; кросфейди та перевірка на фізичному пристрої ще не завершені.");
        note.setTextColor(0xffaeb9ca); note.setTextSize(11); note.setPadding(4,3,4,0); root.addView(note);
        handler.post(progressTick);
    }
    private final Runnable progressTick=new Runnable(){public void run(){
        if(preview!=null&&preview.isPlaying()&&!updatingSeek){int p=preview.getCurrentPosition();seek.setProgress(p);syncAudioToVideo();}
        handler.postDelayed(this,250);
    }};
    @Override protected void onDestroy(){handler.removeCallbacks(progressTick);for(MediaPlayer p:audioPlayers)if(p!=null)try{p.release();}catch(Exception ignored){}super.onDestroy();}
    private void addButton(LinearLayout bar,String t,View.OnClickListener l) {
        Button b=new Button(this); b.setText(t); b.setTextSize(10); b.setMinWidth(0); b.setPadding(5,2,5,2); b.setOnClickListener(l); bar.addView(b);
    }
    private void pickAllVideos() {
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT); i.setType("video/*"); i.addCategory(Intent.CATEGORY_OPENABLE);
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i,PICK_VIDEO);
    }
    private void pick(int code,String type) {
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT); i.setType(type); i.addCategory(Intent.CATEGORY_OPENABLE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i,code);
    }
    @Override protected void onActivityResult(int req,int res,Intent data) {
        super.onActivityResult(req,res,data);
        if(res!=RESULT_OK||data==null)return;
        if(req==PICK_VIDEO){
            int added=0;
            if(data.getClipData()!=null){
                for(int i=0;i<data.getClipData().getItemCount();i++){
                    Uri u=data.getClipData().getItemAt(i).getUri();
                    keepPermission(u); addVideo(u); added++;
                }
            }else if(data.getData()!=null){Uri u=data.getData();keepPermission(u);addVideo(u);added++;}
            if(added>0){selected=clips.size()-1;playSelected();drawTracks();status.setText("  Додано відео: "+added+" · всього "+clips.size());}
            return;
        }
        if(data.getData()==null)return;
        Uri u=data.getData(); keepPermission(u);
        if(req==PICK_AUDIO){music=u;audioTracks.add(u);audioVolumes.add(0.75f);audioMuted.add(false);prepareAudioPlayers();drawTracks();status.setText("  Повну пісню додано на нижню аудіодоріжку");}
        if(req==SAVE_VIDEO)exportTrimmed(u);
    }
    private void keepPermission(Uri u){try{getContentResolver().takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}}
    private void addVideo(Uri u){clips.add(u);trimIn.add(0L);trimOut.add(-1L);clipStartMs.add(-1L);}
    private void playSelected(){
        if(selected<0||selected>=clips.size())return;
        preview.setVideoURI(clips.get(selected));
        preview.setOnPreparedListener(mp->{
            durationMs=mp.getDuration(); seek.setMax(Math.max(1,durationMs));
            long end=trimOut.get(selected)<0?durationMs:Math.min(trimOut.get(selected),(long)durationMs);
            mp.seekTo((int)Math.min(trimIn.get(selected),end));
            updateTrimLabel(); syncAudioToVideo(); mp.start();
        });
        status.setText("  Кліп "+(selected+1)+" / "+clips.size());
    }
    private int playhead(){return preview==null?0:preview.getCurrentPosition();}
    private void markIn(){
        if(!validSelection())return; long p=playhead(); long end=trimOut.get(selected)<0?durationMs:trimOut.get(selected);
        if(p>=end){status.setText("  IN має бути раніше за OUT");return;}
        long previousIn=trimIn.get(selected);
        if(clipStartMs.get(selected)>=0)clipStartMs.set(selected,Math.max(0L,clipStartMs.get(selected)+(p-previousIn)));
        trimIn.set(selected,p); updateTrimLabel(); status.setText("  IN: "+time(p));
    }
    private void markOut(){
        if(!validSelection())return; long p=playhead();
        if(p<=trimIn.get(selected)){status.setText("  OUT має бути пізніше за IN");return;}
        trimOut.set(selected,p); updateTrimLabel(); status.setText("  OUT: "+time(p));
    }
    private void resetTrim(){if(!validSelection())return;long previousIn=trimIn.get(selected);if(clipStartMs.get(selected)>=0)clipStartMs.set(selected,Math.max(0L,clipStartMs.get(selected)-previousIn));trimIn.set(selected,0L);trimOut.set(selected,-1L);updateTrimLabel();status.setText("  Межі скинуто");}
    private boolean validSelection(){if(selected<0||selected>=clips.size()){status.setText("  Спочатку виберіть кліп");return false;}return true;}
    private String time(long ms){return String.format(java.util.Locale.US,"%02d:%02d.%03d",ms/60000,(ms/1000)%60,ms%1000);}
    private void updateTrimLabel(){
        if(trimLabel==null)return;
        if(!validSelectionSilent()){trimLabel.setText("IN 00:00.000     OUT —");return;}
        long a=trimIn.get(selected),b=trimOut.get(selected)<0?durationMs:trimOut.get(selected);
        trimLabel.setText("IN  "+time(a)+"       OUT  "+(b>0?time(b):"кінець кліпу"));
    }
    private boolean validSelectionSilent(){return selected>=0&&selected<clips.size();}
    private void removeClip(){if(!validSelection())return;clips.remove(selected);trimIn.remove(selected);trimOut.remove(selected);clipStartMs.remove(selected);selected=clips.isEmpty()?-1:Math.min(selected,clips.size()-1);drawTracks();if(selected>=0)playSelected();else{preview.stopPlayback();durationMs=0;seek.setProgress(0);updateTrimLabel();status.setText("  Таймлайн пуст");}}
    private void moveClip(int d){int n=selected+d;if(selected<0||n<0||n>=clips.size())return;Uri u=clips.remove(selected);Long a=trimIn.remove(selected),b=trimOut.remove(selected),t=clipStartMs.remove(selected);clips.add(n,u);trimIn.add(n,a);trimOut.add(n,b);clipStartMs.add(n,t);selected=n;drawTracks();playSelected();updateTrimLabel();}
    private void drawTracks(){
        tracks.removeAllViews();
        TextView vh=new TextView(this);vh.setText("ВІДЕО 1");vh.setTextColor(0xff8fc8ff);tracks.addView(vh);
        videoLane=new LinearLayout(this);videoLane.setOrientation(0);tracks.addView(videoLane);
        for(int i=0;i<clips.size();i++){final int ix=i;TextView c=new TextView(this);c.setText((i==selected?"▶ ":"")+"Кліп "+(i+1)+(clipStartMs.get(i)>=0?" · "+time(clipStartMs.get(i)):""));c.setTextColor(-1);c.setGravity(Gravity.CENTER);c.setPadding(16,12,16,12);c.setBackgroundColor(i==selected?0xff167da7:0xff31516b);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(135,48);p.setMargins(3,3,3,3);videoLane.addView(c,p);c.setOnClickListener(v->{selected=ix;drawTracks();playSelected();updateTrimLabel();});}
        TextView ah=new TextView(this);ah.setText("АУДІОДОРІЖКА 1 · ПОВНА ПІСНЯ");ah.setTextColor(0xff9ee0b0);ah.setPadding(2,8,2,3);tracks.addView(ah);
        audioLane=new LinearLayout(this);audioLane.setOrientation(0);tracks.addView(audioLane);
        if(audioTracks.isEmpty()){
            TextView empty=new TextView(this);empty.setText("＋ Додайте повну пісню");empty.setTextColor(0xff9ee0b0);empty.setGravity(Gravity.CENTER);empty.setBackgroundColor(0xff244638);empty.setPadding(16,10,16,10);audioLane.addView(empty,new LinearLayout.LayoutParams(260,42));
        }else{
            for(int i=0;i<audioTracks.size();i++){
                TextView song=new TextView(this);song.setText("♫ ПІСНЯ "+(i+1)+" · від початку до кінця");song.setTextColor(0xffeaffef);song.setGravity(Gravity.CENTER);song.setBackgroundColor(0xff24734d);song.setPadding(18,10,18,10);
                LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(Math.max(320,clips.size()*140),42);ap.setMargins(3,2,3,2);audioLane.addView(song,ap);
            }
        }
    }

    private void splitClip(){
        if(!validSelection())return;
        long p=playhead(), a=trimIn.get(selected), b=trimOut.get(selected)<0?durationMs:trimOut.get(selected);
        if(p<=a+100||p>=b-100){status.setText("  Поставте курсор всередині фрагмента");return;}
        Uri u=clips.get(selected); clips.add(selected+1,u);
        long oldOut=trimOut.get(selected); trimOut.set(selected,p);
        long rightStart=clipStartMs.get(selected)<0?-1L:clipStartMs.get(selected)+(p-a);
        clipStartMs.add(selected+1,rightStart);
        trimIn.add(selected+1,p); trimOut.add(selected+1,oldOut);
        selected++; drawTracks(); playSelected(); updateTrimLabel(); status.setText("  Кліп розділено на дві частини");
    }
    private void editTitle(){
        EditText input=new EditText(this); input.setSingleLine(false); input.setText(titleText); input.setHint("Текст титру");
        new android.app.AlertDialog.Builder(this).setTitle("Титр у предпрослуховуванні").setView(input)
          .setPositiveButton("Застосувати",(d,w)->{titleText=input.getText().toString();titleOverlay.setText(titleText);status.setText("  Титр застосовано до предпрослуховування");})
          .setNegativeButton("Скасувати",null).show();
    }
    private void chooseFilter(){
        final String[] names={"Без фільтра","Теплий","Холодний","Віньєтка (легка)","Монохромне тонування"};
        final int[] colors={Color.TRANSPARENT,0x22ff9b45,0x223d8fff,0x44000000,0x33808080};
        new android.app.AlertDialog.Builder(this).setTitle("Фільтр предпрослуховування").setItems(names,(d,which)->{
            filterOverlay.setBackgroundColor(colors[which]);
            status.setText("  Фільтр предпрослуховування: "+names[which]+" (не входить у фінальний рендер)");
        }).show();
    }
    private void prepareAudioPlayers(){
        for(MediaPlayer p:audioPlayers)if(p!=null)try{p.release();}catch(Exception ignored){}
        audioPlayers.clear();
        for(int i=0;i<audioTracks.size();i++){
            Uri u=audioTracks.get(i);
            try{
                MediaPlayer p=new MediaPlayer(); p.setDataSource(this,u); p.setLooping(true);
                float volume=audioMuted.get(i)?0f:audioVolumes.get(i); p.setVolume(volume,volume);
                p.setOnPreparedListener(mp->{if(preview!=null&&preview.isPlaying()){mp.seekTo(timelinePlayhead());mp.start();}});
                p.prepareAsync(); audioPlayers.add(p);
            }catch(Exception e){audioPlayers.add(null);status.setText("  Не вдалося відкрити аудіо: "+e.getMessage());}
        }
    }
    private int timelinePlayhead(){
        if(preview==null)return 0;
        long sourcePosition=preview.getCurrentPosition();
        if(selected>=0&&selected<clips.size()){
            long sourceIn=trimIn.get(selected);
            long timelineStart=clipStartMs.get(selected);
            long position=timelineStart>=0?timelineStart+sourcePosition-sourceIn:sourcePosition-sourceIn;
            return (int)Math.max(0L,Math.min(Integer.MAX_VALUE,position));
        }
        return (int)Math.max(0L,sourcePosition);
    }
    private void syncAudioToVideo(){
        if(preview==null)return; int pos=timelinePlayhead();
        for(MediaPlayer p:audioPlayers)if(p!=null)try{
            if(p.isPlaying()){if(Math.abs(p.getCurrentPosition()-pos)>500)p.seekTo(pos);}
            else {p.seekTo(pos);if(preview.isPlaying())p.start();}
        }catch(Exception ignored){}
    }
    private void stopAudio(){for(MediaPlayer p:audioPlayers)if(p!=null)try{if(p.isPlaying())p.pause();}catch(Exception ignored){}}

    private void autoSyncBySong(){
        if(audioTracks.isEmpty()){
            status.setText("  Додайте пісню на аудіодоріжку — вона буде еталоном");
            return;
        }
        if(clips.size()<2){
            status.setText("  Додайте щонайменше два відеофрагменти");
            return;
        }
        status.setText("  Аналіз звукових хвиль... не закривайте редактор");
        new Thread(()->{
            try{
                float[] song=AudioSyncEngine.decodeEnvelope(this,audioTracks.get(0));
                ArrayList<float[]> envelopes=new ArrayList<>();
                ArrayList<Integer> originalIndices=new ArrayList<>();
                ArrayList<String> failures=new ArrayList<>();
                for(int i=0;i<clips.size();i++){
                    try{
                        envelopes.add(AudioSyncEngine.decodeEnvelope(this,clips.get(i)));
                        originalIndices.add(i);
                    }catch(Exception e){
                        failures.add("Кліп "+(i+1)+": "+(e.getMessage()==null?"немає аудіо":e.getMessage()));
                    }
                }
                ArrayList<AudioSyncEngine.Match> matches=new ArrayList<>(AudioSyncEngine.sortBySongPosition(song,envelopes));
                runOnUiThread(()->{
                    if(matches.isEmpty()){
                        status.setText("  Не знайдено відео з придатною звуковою доріжкою");
                        return;
                    }
                    StringBuilder report=new StringBuilder("Збіги з основною піснею:\n");
                    for(AudioSyncEngine.Match m:matches){
                        int ix=originalIndices.get(m.clipIndex);
                        report.append("Кліп ").append(ix+1).append(": ");
                        if(m.offsetMs<0) report.append("збіг не знайдено");
                        else report.append(time(m.offsetMs)).append("  •  ").append(Math.round(m.confidence*100)).append("%");
                        report.append("\n");
                    }
                    if(!failures.isEmpty()) report.append("\nПропущено: ").append(failures.size()).append(" кліп(ів) без декодованого звуку.");
                    new android.app.AlertDialog.Builder(this)
                        .setTitle("Результат автосинхронізації")
                        .setMessage(report.toString())
                        .setPositiveButton("Розставити за піснею",(d,w)->{
                            ArrayList<Uri> orderedClips=new ArrayList<>();
                            ArrayList<Long> orderedIn=new ArrayList<>(),orderedOut=new ArrayList<>(),orderedStarts=new ArrayList<>();
                            for(AudioSyncEngine.Match m:matches){
                                int ix=originalIndices.get(m.clipIndex);
                                orderedClips.add(clips.get(ix));orderedIn.add(trimIn.get(ix));orderedOut.add(trimOut.get(ix));orderedStarts.add(m.offsetMs<0?-1L:m.offsetMs+trimIn.get(ix));
                            }
                            boolean[] included=new boolean[clips.size()];
                            for(Integer ix:originalIndices)included[ix]=true;
                            for(int i=0;i<clips.size();i++)if(!included[i]){
                                orderedClips.add(clips.get(i));orderedIn.add(trimIn.get(i));orderedOut.add(trimOut.get(i));orderedStarts.add(-1L);
                            }
                            clips.clear();clips.addAll(orderedClips);
                            trimIn.clear();trimIn.addAll(orderedIn);
                            trimOut.clear();trimOut.addAll(orderedOut);
                            clipStartMs.clear();clipStartMs.addAll(orderedStarts);
                            selected=clips.isEmpty()?-1:0;
                            drawTracks();
                            if(selected>=0)playSelected();
                            status.setText("  Відеофрагменти розставлено за позицією у пісні");
                        })
                        .setNegativeButton("Скасувати",null).show();
                });
            }catch(Exception e){
                String message=e.getMessage()==null?"невідома помилка":e.getMessage();
                runOnUiThread(()->status.setText("  Помилка аналізу аудіо: "+message));
            }
        }).start();
    }

    private void showAudioMixer(){
        if(audioTracks.isEmpty()){status.setText("  Спочатку додайте аудіодоріжку");return;}
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(1);panel.setPadding(20,8,20,8);
        for(int i=0;i<audioTracks.size();i++){
            final int index=i;
            TextView label=new TextView(this);label.setText("Аудіодоріжка "+(i+1)+" — "+(audioMuted.get(i)?"вимкнена":Math.round(audioVolumes.get(i)*100)+"%"));label.setTextColor(Color.WHITE);panel.addView(label);
            SeekBar volume=new SeekBar(this);volume.setMax(100);volume.setProgress(Math.round(audioVolumes.get(i)*100));volume.setEnabled(!audioMuted.get(i));panel.addView(volume);
            volume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                public void onProgressChanged(SeekBar s,int value,boolean user){if(user){audioVolumes.set(index,value/100f);label.setText("Аудіодоріжка "+(index+1)+" — "+value+"%");applyAudioVolume(index);}}
                public void onStartTrackingTouch(SeekBar s){}
                public void onStopTrackingTouch(SeekBar s){}
            });
            CheckBox mute=new CheckBox(this);mute.setText("Без звуку");mute.setTextColor(Color.WHITE);mute.setChecked(audioMuted.get(i));panel.addView(mute);
            mute.setOnCheckedChangeListener((button,checked)->{audioMuted.set(index,checked);volume.setEnabled(!checked);applyAudioVolume(index);label.setText("Аудіодоріжка "+(index+1)+" — "+(checked?"вимкнена":Math.round(audioVolumes.get(index)*100)+"%"));});
        }
        new android.app.AlertDialog.Builder(this).setTitle("Мікшер аудіо (попередній перегляд)")
          .setView(panel).setPositiveButton("Готово",null).show();
    }
    private void applyAudioVolume(int index){
        if(index<0||index>=audioPlayers.size())return;
        MediaPlayer player=audioPlayers.get(index);if(player==null)return;
        float value=audioMuted.get(index)?0f:audioVolumes.get(index);try{player.setVolume(value,value);}catch(Exception ignored){}
    }
    @Override protected void onPause(){super.onPause();stopAudio();}

    private void exportDialog(){
        if(!validSelection())return;
        long end=trimOut.get(selected)<0?durationMs:trimOut.get(selected);
        if(end<=trimIn.get(selected)){status.setText("  Встановіть коректні IN/OUT");return;}
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("video/mp4");i.putExtra(Intent.EXTRA_TITLE,"ProMontage4K-trimmed.mp4");startActivityForResult(i,SAVE_VIDEO);
    }
    private void exportTrimmed(Uri dest){
        if(clips.isEmpty()){status.setText("  Додайте відео перед експортом");return;}
        ArrayList<Uri> videoSnapshot=new ArrayList<>(clips);
        ArrayList<Long> inSnapshot=new ArrayList<>(trimIn);
        ArrayList<Long> outSnapshot=new ArrayList<>(trimOut);
        ArrayList<Long> startSnapshot=new ArrayList<>(clipStartMs);
        ArrayList<Uri> audioSnapshot=new ArrayList<>(audioTracks);
        status.setText("  Рендер повного монтажу H.264/AAC...");
        new Thread(() -> {
            try {
                MontageExportEngine.export(this,videoSnapshot,inSnapshot,outSnapshot,startSnapshot,audioSnapshot,dest,
                    new MontageExportEngine.Callback(){
                        @Override public void onCompleted(){
                            runOnUiThread(()->status.setText("  Увесь монтаж MP4 успішно збережено"));
                        }
                        @Override public void onError(String message){
                            runOnUiThread(()->status.setText("  Помилка рендеру: "+message));
                        }
                    });
            } catch(Exception e) {
                String message=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
                runOnUiThread(()->status.setText("  Не вдалося підготувати монтаж: "+message));
            }
        }, "ProMontagePrepare").start();
    }}