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
import java.util.ArrayList;

public class MainActivity extends Activity {
    private final ArrayList<Uri> clips = new ArrayList<>();
    private LinearLayout tracks;
    private VideoView preview;
    private TextView status;
    private static final int PICK_VIDEO = 41;

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().getDecorView().setSystemUiVisibility(5894 | 1024 | 512);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(16,12,16,12);
        root.setBackgroundColor(Color.rgb(17,20,29));
        setContentView(root);
        TextView title = new TextView(this);
        title.setText("ProMontage 4K   •   МОНТАЖНАЯ СТУДИЯ");
        title.setTextColor(Color.WHITE); title.setTextSize(20); title.setPadding(4,4,4,10);
        root.addView(title);
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL); root.addView(toolbar);
        addButton(toolbar,"＋ Добавить видео",v->pickVideo());
        addButton(toolbar,"▶ Воспроизвести",v->{ if(preview!=null) preview.start(); });
        addButton(toolbar,"Ⅱ Пауза",v->{ if(preview!=null) preview.pause(); });
        status = new TextView(this); status.setTextColor(0xffc4ccda); status.setText("  Добавьте ролики");
        toolbar.addView(status,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout work = new LinearLayout(this);
        work.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(-1,0,1);
        wp.topMargin=10; root.addView(work,wp);
        preview = new VideoView(this); preview.setBackgroundColor(Color.BLACK);
        work.addView(preview,new LinearLayout.LayoutParams(0,-1,1.3f));
        TextView hint = new TextView(this);
        hint.setText("ПРЕДПРОСМОТР\n\nДобавьте видео через кнопку выше.\n\nАльбомная ориентация • интерфейс для планшета");
        hint.setTextColor(0xffdce4f2); hint.setGravity(Gravity.CENTER); hint.setTextSize(16);
        work.addView(hint,new LinearLayout.LayoutParams(0,-1,1));
        TextView label = new TextView(this);
        label.setText("ТАЙМЛАЙН  /  ВИДЕО"); label.setTextColor(0xff8fc8ff);
        label.setPadding(2,10,2,6); root.addView(label);
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setBackgroundColor(0xff252c3b); root.addView(scroll,new LinearLayout.LayoutParams(-1,145));
        tracks = new LinearLayout(this); tracks.setOrientation(LinearLayout.VERTICAL); tracks.setPadding(8,8,8,8);
        scroll.addView(tracks); drawTracks();
    }
    private void addButton(LinearLayout bar,String text,View.OnClickListener click) {
        Button b=new Button(this); b.setText(text); b.setTextSize(12); b.setOnClickListener(click); bar.addView(b);
    }
    private void pickVideo() {
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT); i.setType("video/*");
        i.addCategory(Intent.CATEGORY_OPENABLE); i.addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION|Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivityForResult(i,PICK_VIDEO);
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request==PICK_VIDEO && result==RESULT_OK && data!=null && data.getData()!=null) {
            Uri uri=data.getData();
            try { getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch(Exception ignored) {}
            clips.add(uri);
            if(clips.size()==1) { preview.setVideoURI(uri); preview.setOnPreparedListener(MediaPlayer::start); }
            status.setText("  Клипов: "+clips.size()); drawTracks();
        }
    }
    private void drawTracks() {
        tracks.removeAllViews();
        TextView row=new TextView(this); row.setText("ВИДЕО 1     "+clips.size()+" клип(ов)");
        row.setTextColor(Color.WHITE); row.setPadding(8,6,8,6); tracks.addView(row);
        LinearLayout lane=new LinearLayout(this); lane.setOrientation(LinearLayout.HORIZONTAL); tracks.addView(lane);
        for(int n=0;n<clips.size();n++) {
            TextView clip=new TextView(this); clip.setText("  ▶ Клип "+(n+1)+"  ");
            clip.setTextColor(Color.WHITE); clip.setGravity(Gravity.CENTER);
            clip.setBackgroundColor(0xff236b91); clip.setPadding(18,18,18,18);
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(200,62); p.setMargins(3,3,3,3); lane.addView(clip,p);
            final int index=n; clip.setOnClickListener(v->{ preview.setVideoURI(clips.get(index)); preview.start(); });
        }
        TextView audio=new TextView(this); audio.setText("АУДИО 1     (дорожка пока пустая)");
        audio.setTextColor(0xffb7e5c4); audio.setPadding(8,16,8,16); tracks.addView(audio);
    }
}
