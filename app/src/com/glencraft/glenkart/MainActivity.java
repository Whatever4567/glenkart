package com.glencraft.glenkart;

import android.app.Activity;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.WindowManager;

public class MainActivity extends Activity {
  private GameView game;

  @Override protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    game = new GameView(this);
    setContentView(game);
  }

  @Override protected void onResume() {
    super.onResume();
    if (game != null) game.onResume();
  }

  @Override protected void onPause() {
    if (game != null) game.onPause();
    super.onPause();
  }

  @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
    return game != null && game.onKey(keyCode, true) || super.onKeyDown(keyCode, event);
  }

  @Override public boolean onKeyUp(int keyCode, KeyEvent event) {
    return game != null && game.onKey(keyCode, false) || super.onKeyUp(keyCode, event);
  }

  @Override public boolean onGenericMotionEvent(MotionEvent event) {
    return game != null && game.onGenericMotion(event) || super.onGenericMotionEvent(event);
  }
}
