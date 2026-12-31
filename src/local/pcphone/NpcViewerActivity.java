package local.pcphone;

import android.app.Activity;
import android.os.Bundle;

// A screen without its own content that shows a chat 3D file in the full-screen viewer (ModelViewer) when the protocol
// asks for it (npc open, NpcAnimCommand) rather than a tap on the chat bubble; it ends when the viewer closes.
public class NpcViewerActivity extends Activity {

    static final String HASH = "hash";
    static final String LABEL = "label";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String hash = getIntent().getStringExtra(HASH);
        String label = getIntent().getStringExtra(LABEL);
        if (hash == null) {
            finish();
            return;
        }
        ModelViewer.show(this, hash, label == null ? "" : label, this::finish);
    }
}
