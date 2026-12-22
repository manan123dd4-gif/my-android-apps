package app.strictlock.victim;

import android.app.Activity;
import android.app.PictureInPictureParams;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.widget.TextView;

/** Shows a red screen. With the extra "pip" it shrinks to a floating window. */
public class VictimActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextView text = new TextView(this);
        text.setText("VICTIM");
        text.setTextSize(48);
        text.setBackgroundColor(Color.RED);
        setContentView(text);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (getIntent().getBooleanExtra("pip", false)) {
            getIntent().removeExtra("pip");
            enterPictureInPictureMode(new PictureInPictureParams.Builder().build());
        }
    }
}
