package io.jingyue.rurinokasane;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import org.majiro.player.GameActivity;

/** One fixed Chinese game; archives are read directly from the installed APK. */
public final class RurinokasaneActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        Intent game = new Intent(this, GameActivity.class);
        game.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        game.putExtra("game_title", getString(R.string.app_name));
        game.putExtra("standalone_game", true);
        game.putExtra("bundled_assets", true);
        game.putExtra("override_text_mode", "local");
        game.putExtra("override_touch_keys", false);
        startActivity(game);
        finish();
    }
}
