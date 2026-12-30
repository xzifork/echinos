package com.example.testmail;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.List;

/**
 * A mail app for the end-to-end tests: shows the mail it is given, and copies the attached files to its external files folder,
 * where scripts/run.sh compares them. It sends nothing.
 */
public class MailActivity extends Activity {
    private LinearLayout page;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        // Below the status bar and the title.
        page.setPadding(40, 420, 40, 40);
        setContentView(page);

        Intent mail = getIntent();
        show("To: " + String.join(", ", mail.getStringArrayExtra(Intent.EXTRA_EMAIL)));
        show("Subject: " + mail.getStringExtra(Intent.EXTRA_SUBJECT));
        show(mail.getStringExtra(Intent.EXTRA_TEXT));
        List<Uri> files = mail.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
        try {
            for (Uri file : files) copy(file);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        show(files.size() + " files received");
    }

    private void show(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        page.addView(view);
    }

    private void copy(Uri file) throws IOException {
        try (Cursor about = getContentResolver().query(file, null, null, null, null);
                InputStream in = getContentResolver().openInputStream(file)) {
            about.moveToFirst();
            String name = about.getString(about.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME));
            long size = about.getLong(about.getColumnIndexOrThrow(OpenableColumns.SIZE));
            File copy = new File(getExternalFilesDir(null), name);
            if (Files.copy(in, copy.toPath()) != size) throw new IOException(name + " is not complete");
        }
    }
}
