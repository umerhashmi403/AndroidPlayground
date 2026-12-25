package app.sgtest;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

/**
 * Opens a picker the way an app such as Maps would, for the photo-picker probe: extra "kind" is
 * pick_images (Android's photo picker), get_content or open_document (both for images).
 */
public class PickActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String kind = getIntent().getStringExtra("kind");
        Intent i;
        if ("get_content".equals(kind)) {
            i = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        } else if ("open_document".equals(kind)) {
            i = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        } else {
            i = new Intent("android.provider.action.PICK_IMAGES");
        }
        try {
            startActivityForResult(i, 1);
            Log.i("SGTest", "picker " + kind + ": started");
        } catch (RuntimeException e) {
            Log.w("SGTest", "picker " + kind + ": " + e);
            setTitle("picker failed: " + e.getClass().getSimpleName());
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        Log.i("SGTest", "picker result " + resultCode);
        finish();
    }
}
