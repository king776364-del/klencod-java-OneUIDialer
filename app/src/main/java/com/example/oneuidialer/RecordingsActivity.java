package com.example.oneuidialer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.ListView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** قائمة تسجيلات المكالمات: ضغطة للتشغيل/الإيقاف، ضغطة مطولة للحذف */
public class RecordingsActivity extends Activity {

    private final List<File> files = new ArrayList<File>();
    private BaseAdapter adapter;
    private TextView txtEmpty;
    private MediaPlayer player;
    private int playingIndex = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_recordings);
        txtEmpty = (TextView) findViewById(R.id.txtEmptyRec);

        findViewById(R.id.btnBackRec).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        adapter = new BaseAdapter() {
            @Override
            public int getCount() {
                return files.size();
            }

            @Override
            public Object getItem(int position) {
                return files.get(position);
            }

            @Override
            public long getItemId(int position) {
                return position;
            }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View row = convertView;
                if (row == null) {
                    row = LayoutInflater.from(RecordingsActivity.this)
                            .inflate(R.layout.item_row, parent, false);
                }
                bindRow(row, position);
                return row;
            }
        };

        ListView list = (ListView) findViewById(R.id.listRec);
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> p, View v, int position, long id) {
                togglePlay(position);
            }
        });
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> p, View v, int position, long id) {
                confirmDelete(position);
                return true;
            }
        });
        load();
    }

    @Override
    protected void onDestroy() {
        stopPlayback();
        super.onDestroy();
    }

    private void load() {
        files.clear();
        File[] fs = CallRecorder.dir(this).listFiles();
        if (fs != null) {
            for (int i = 0; i < fs.length; i++) {
                if (fs[i].isFile() && fs[i].getName().endsWith(".m4a")) files.add(fs[i]);
            }
            Collections.sort(files, new Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    return Long.compare(b.lastModified(), a.lastModified());
                }
            });
        }
        adapter.notifyDataSetChanged();
        txtEmpty.setVisibility(files.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void bindRow(View row, int position) {
        File f = files.get(position);
        String base = f.getName().replace(".m4a", "");
        String[] parts = base.split("_");
        String number = parts.length >= 4 ? parts[3] : "";
        String name = "";
        if (number.length() > 0 && !"unknown".equals(number)) name = Util.lookupName(this, number);
        String title = name.length() > 0 ? name
                : (number.length() > 0 && !"unknown".equals(number) ? number
                : getString(R.string.call_unknown_number));

        String when = DateUtils.formatDateTime(this, f.lastModified(),
                DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME | DateUtils.FORMAT_ABBREV_MONTH);
        long kb = Math.max(1, f.length() / 1024);

        TextView avatar = (TextView) row.findViewById(R.id.txtAvatar);
        View person = row.findViewById(R.id.imgPerson);
        View avatarBox = row.findViewById(R.id.avatarBox);
        person.setVisibility(View.GONE);
        avatar.setText(position == playingIndex ? "■" : "▶");
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(position == playingIndex ? 0xFF2FBF5B : Util.colorForName(title));
        avatarBox.setBackground(gd);

        ((TextView) row.findViewById(R.id.txtName)).setText(title);
        ((TextView) row.findViewById(R.id.txtSub)).setText(when + "  •  " + kb + " KB");
        row.findViewById(R.id.imgCall).setVisibility(View.GONE);
        row.findViewById(R.id.rowCard).setBackgroundResource(R.drawable.row_single);
    }

    private void togglePlay(int position) {
        if (position < 0 || position >= files.size()) return;
        boolean same = position == playingIndex;
        stopPlayback();
        if (same) {
            adapter.notifyDataSetChanged();
            return;
        }
        try {
            player = new MediaPlayer();
            player.setDataSource(files.get(position).getAbsolutePath());
            player.prepare();
            player.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mp) {
                    stopPlayback();
                    adapter.notifyDataSetChanged();
                }
            });
            player.start();
            playingIndex = position;
        } catch (Exception e) {
            stopPlayback();
        }
        adapter.notifyDataSetChanged();
    }

    private void stopPlayback() {
        playingIndex = -1;
        if (player != null) {
            try {
                player.stop();
            } catch (Exception ignored) {
            }
            try {
                player.release();
            } catch (Exception ignored) {
            }
            player = null;
        }
    }

    private void confirmDelete(final int position) {
        if (position < 0 || position >= files.size()) return;
        new AlertDialog.Builder(this)
                .setTitle(R.string.rec_delete_title)
                .setPositiveButton(R.string.yes, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        stopPlayback();
                        files.get(position).delete();
                        load();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }
}
