package t;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Shows and stores what a mail app gets. */
public class Compose extends Activity {
    private LinearLayout page;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(40, 420, 40, 40);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(page);
        setContentView(scroll);
        setTitle(getPackageName());
        Button again = new Button(this);
        again.setText("Read again");
        again.setOnClickListener(v -> store("again"));
        page.addView(again);
        store("first");
    }

    private void say(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        page.addView(view);
    }

    private void store(String folder) {
        File out = new File(getExternalFilesDir(null), folder);
        out.mkdirs();
        StringBuilder log = new StringBuilder();
        Intent mail = getIntent();
        try {
            log.append("app: ").append(getPackageName()).append("\naction: ").append(mail.getAction())
                .append("\ntype: ").append(mail.getType()).append("\nflags: ").append(Integer.toHexString(mail.getFlags()))
                .append("\nto: ").append(Arrays.toString(mail.getStringArrayExtra(Intent.EXTRA_EMAIL)))
                .append("\nsubject: ").append(mail.getStringExtra(Intent.EXTRA_SUBJECT))
                .append("\ntext: ").append(mail.getStringExtra(Intent.EXTRA_TEXT)).append("\n");
            ArrayList<Uri> streams = mail.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            for (Uri uri : streams == null ? new ArrayList<Uri>() : streams) {
                String name;
                try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
                    c.moveToFirst();
                    name = c.getString(c.getColumnIndexOrThrow("_display_name"));
                    log.append("file: ").append(name).append(", ").append(c.getLong(c.getColumnIndexOrThrow("_size")));
                }
                log.append(" bytes, ").append(getContentResolver().getType(uri)).append("\n");
                File copy = new File(out, name);
                try (InputStream in = getContentResolver().openInputStream(uri); OutputStream to = new FileOutputStream(copy)) {
                    byte[] buffer = new byte[65536];
                    for (int n; (n = in.read(buffer)) > 0; ) to.write(buffer, 0, n);
                }
                try (OutputStream to = getContentResolver().openOutputStream(uri)) {
                    log.append("WRITABLE!\n");
                } catch (SecurityException | IOException e) {
                    log.append("not writable\n");
                }
                Bitmap bitmap = BitmapFactory.decodeFile(copy.getPath());
                if (bitmap != null) {
                    ImageView view = new ImageView(this);
                    view.setImageBitmap(Bitmap.createScaledBitmap(bitmap, 200, 200 * bitmap.getHeight() / bitmap.getWidth(), true));
                    page.addView(view);
                }
            }
        } catch (Exception e) {
            log.append("ERROR ").append(e).append("\n");
        }
        say(folder + "\n" + log);
        try (OutputStream to = new FileOutputStream(new File(out, "mail.txt"))) {
            to.write(log.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            say("" + e);
        }
    }
}
