package com.glencraft.glenkart;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import java.util.ArrayList;
import java.util.Random;

/**
 * GlenKart — original Scottish arcade kart racer.
 * Mode-7 perspective track + touch/gamepad + AudioTrack synth.
 * Zero Nintendo content. Zero food words.
 */
public class GameView extends SurfaceView implements SurfaceHolder.Callback, Runnable {
  static final int MAP = 512;
  static final int LAPS = 3;
  static final String[] ORD = {"1st","2nd","3rd","4th","5th","6th"};

  final SurfaceHolder holder;
  Thread thread;
  volatile boolean running;
  final AudioEngine audio = new AudioEngine();
  final Random rng = new Random(7);

  // screens: 0 title, 1 select, 2 countdown, 3 race, 4 finish
  int screen = 0;
  int selRacer = 0, selTrack = 0;
  int countdown = 3;
  long countAt, raceStart, finishAt;
  float raceTime;
  boolean muted;

  // track
  Bitmap mapBmp;
  int[] mapPix;
  float[] pathX, pathY;
  int pathN;
  float[] boostX, boostY;
  int boostN;
  float[] boxX, boxY;
  boolean[] boxAlive;
  int boxN;
  int trackTheme; // 0 dalmuir 1 lomond 2 clydebank
  float[] propX, propY; int[] propKind; int propN;
  int skyR, skyG, skyB, grassR, grassG, grassB;

  // karts
  static class Kart {
    float x, y, a, speed, drift, driftBoost;
    int lap, checkpoint;
    float progress;
    boolean ai, finished;
    int place;
    int item = -1; // -1 none
    float stun, shield, turbo;
    int spark; // 0 none 1 blue 2 orange
    float steer;
    int color, accent;
    float spdStat, accStat, hanStat;
    String name;
  }
  final Kart[] karts = new Kart[6];
  Kart player;

  // hazards / projectiles
  final ArrayList<float[]> thistles = new ArrayList<>(); // x,y,life
  final ArrayList<float[]> stones = new ArrayList<>(); // x,y,a,life

  // input
  float axisSteer;
  boolean keyL, keyR, keyBrake, keyDrift, keyItem, keyGas;
  boolean touchL, touchR, touchBrake, touchDrift, touchItem;
  final RectF btnL = new RectF(), btnR = new RectF(), btnBrake = new RectF();
  final RectF btnDrift = new RectF(), btnItem = new RectF(), btnMute = new RectF();
  final RectF btnPlay = new RectF(), btnStart = new RectF(), btnBack = new RectF();
  final RectF[] racerHit = new RectF[4];
  final RectF[] trackHit = new RectF[3];

  // render
  final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
  int vw = 1280, vh = 720;
  float fps = 60, fpsAcc; int fpsN;
  long lastFrame;
  final String[] racerNames = {"Frankie","Highland Lad","Loch Nessie","Clyde Bot"};
  final int[] racerCols = {0xFF1A1A28, 0xFF1F5A38, 0xFF1A8A5A, 0xFFB08A20};
  final int[] racerAcc = {0xFFC0C8D8, 0xFFC43C3C, 0xFF7DFFB0, 0xFFE8E8F0};
  final float[][] racerStats = {{0.92f,0.90f,0.90f},{1.05f,0.78f,0.82f},{0.85f,0.88f,1.10f},{0.88f,1.12f,0.85f}};
  final String[] trackNames = {"Dalmuir Circuit","Loch Lomond Loop","Clydebank Shipyard"};

  public GameView(Context ctx) {
    super(ctx);
    holder = getHolder();
    holder.addCallback(this);
    setFocusable(true);
    setFocusableInTouchMode(true);
    text.setTypeface(Typeface.DEFAULT_BOLD);
    for (int i = 0; i < 4; i++) racerHit[i] = new RectF();
    for (int i = 0; i < 3; i++) trackHit[i] = new RectF();
  }

  public void onResume() {
    audio.start();
    running = true;
    thread = new Thread(this, "gk-loop");
    thread.start();
  }

  public void onPause() {
    running = false;
    try { if (thread != null) thread.join(400); } catch (InterruptedException ignored) {}
    audio.stop();
  }

  @Override public void surfaceCreated(SurfaceHolder h) {}
  @Override public void surfaceChanged(SurfaceHolder h, int format, int w, int hgt) {
    vw = Math.max(1, w); vh = Math.max(1, hgt);
    layoutButtons();
  }
  @Override public void surfaceDestroyed(SurfaceHolder h) { running = false; }

  void layoutButtons() {
    float s = Math.min(vw, vh);
    float b = s * 0.16f;
    btnL.set(vw * 0.03f, vh - b - 16, vw * 0.03f + b, vh - 16);
    btnR.set(btnL.right + 12, btnL.top, btnL.right + 12 + b, btnL.bottom);
    btnBrake.set(btnR.right + 10, vh - b * 0.7f - 16, btnR.right + 10 + b * 0.85f, vh - 16);
    btnItem.set(vw - b - vw * 0.03f, vh - b - 16, vw - vw * 0.03f, vh - 16);
    btnDrift.set(btnItem.left - 12 - b, btnItem.top, btnItem.left - 12, btnItem.bottom);
    btnMute.set(vw - 110, 12, vw - 16, 56);
    btnPlay.set(vw * 0.5f - 120, vh * 0.62f, vw * 0.5f + 120, vh * 0.62f + 64);
    btnBack.set(vw * 0.5f - 220, vh * 0.86f, vw * 0.5f - 40, vh * 0.86f + 56);
    btnStart.set(vw * 0.5f + 40, vh * 0.86f, vw * 0.5f + 220, vh * 0.86f + 56);
  }

  public boolean onKey(int code, boolean down) {
    switch (code) {
      case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_A: keyL = down; return true;
      case KeyEvent.KEYCODE_DPAD_RIGHT: case KeyEvent.KEYCODE_D: keyR = down; return true;
      case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_S: keyBrake = down; return true;
      case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_W: keyGas = down; return true;
      case KeyEvent.KEYCODE_BUTTON_L1: case KeyEvent.KEYCODE_BUTTON_R1:
      case KeyEvent.KEYCODE_SPACE: case KeyEvent.KEYCODE_SHIFT_LEFT: keyDrift = down; return true;
      case KeyEvent.KEYCODE_BUTTON_X: case KeyEvent.KEYCODE_BUTTON_Y:
      case KeyEvent.KEYCODE_E: case KeyEvent.KEYCODE_ENTER:
        if (down) keyItem = true; return true;
      case KeyEvent.KEYCODE_BUTTON_A: case KeyEvent.KEYCODE_BUTTON_START:
        if (down && screen == 0) startSelect();
        else if (down && screen == 1) startCountdown();
        return true;
      case KeyEvent.KEYCODE_M:
        if (down) { muted = !muted; audio.setMuted(muted); }
        return true;
    }
    return false;
  }

  public boolean onGenericMotion(MotionEvent e) {
    if ((e.getSource() & 0x01000010) == 0 && (e.getSource() & 0x00000401) == 0) return false;
    float x = e.getAxisValue(MotionEvent.AXIS_HAT_X);
    if (Math.abs(x) < 0.01f) x = e.getAxisValue(MotionEvent.AXIS_X);
    axisSteer = Math.abs(x) > 0.2f ? x : 0f;
    float brake = e.getAxisValue(MotionEvent.AXIS_LTRIGGER);
    float gas = e.getAxisValue(MotionEvent.AXIS_RTRIGGER);
    keyBrake = brake > 0.2f;
    keyGas = gas > 0.2f;
    return true;
  }

  @Override public boolean onTouchEvent(MotionEvent e) {
    int action = e.getActionMasked();
    int n = e.getPointerCount();
    touchL = touchR = touchBrake = touchDrift = touchItem = false;
    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
      return true;
    }
    for (int i = 0; i < n; i++) {
      float x = e.getX(i), y = e.getY(i);
      int act = e.getActionMasked();
      boolean down = act != MotionEvent.ACTION_POINTER_UP || e.getActionIndex() != i;
      if (!down) continue;
      if (screen == 0) {
        if (btnPlay.contains(x, y) && (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_POINTER_DOWN))
          startSelect();
        if (btnMute.contains(x, y) && act == MotionEvent.ACTION_DOWN) {
          muted = !muted; audio.setMuted(muted);
        }
        continue;
      }
      if (screen == 1) {
        if (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_POINTER_DOWN) {
          for (int r = 0; r < 4; r++) if (racerHit[r].contains(x, y)) selRacer = r;
          for (int t = 0; t < 3; t++) if (trackHit[t].contains(x, y)) selTrack = t;
          if (btnStart.contains(x, y)) startCountdown();
          if (btnBack.contains(x, y)) screen = 0;
        }
        continue;
      }
      if (screen == 4) {
        if (btnPlay.contains(x, y) && act == MotionEvent.ACTION_DOWN) startCountdown();
        if (btnBack.contains(x, y) && act == MotionEvent.ACTION_DOWN) screen = 0;
        continue;
      }
      if (btnL.contains(x, y)) touchL = true;
      if (btnR.contains(x, y)) touchR = true;
      if (btnBrake.contains(x, y)) touchBrake = true;
      if (btnDrift.contains(x, y)) touchDrift = true;
      if (btnItem.contains(x, y)) touchItem = true;
      if (btnMute.contains(x, y) && act == MotionEvent.ACTION_DOWN) {
        muted = !muted; audio.setMuted(muted);
      }
    }
    if (touchItem) keyItem = true;
    return true;
  }

  /* ---------------- track ---------------- */
  void buildTrack(int id) {
    trackTheme = id;
    thistles.clear(); stones.clear();
    if (id == 0) { // Dalmuir
      skyR=120; skyG=180; skyB=230; grassR=42; grassG=110; grassB=48;
      bakePath(new float[][]{
        {0.50f,0.78f},{0.68f,0.74f},{0.82f,0.62f},{0.86f,0.45f},{0.80f,0.28f},{0.62f,0.18f},
        {0.45f,0.16f},{0.28f,0.22f},{0.16f,0.36f},{0.14f,0.52f},{0.20f,0.68f},{0.36f,0.78f}
      });
    } else if (id == 1) { // Loch Lomond
      skyR=100; skyG=150; skyB=200; grassR=34; grassG=90; grassB=42;
      bakePath(new float[][]{
        {0.50f,0.82f},{0.70f,0.76f},{0.84f,0.58f},{0.82f,0.38f},{0.70f,0.22f},{0.50f,0.14f},
        {0.30f,0.18f},{0.16f,0.32f},{0.12f,0.50f},{0.18f,0.68f},{0.34f,0.80f}
      });
    } else { // Clydebank Shipyard
      skyR=90; skyG=110; skyB=140; grassR=50; grassG=70; grassB=45;
      bakePath(new float[][]{
        {0.52f,0.80f},{0.72f,0.78f},{0.86f,0.66f},{0.88f,0.48f},{0.78f,0.32f},{0.62f,0.22f},
        {0.48f,0.18f},{0.32f,0.24f},{0.20f,0.38f},{0.16f,0.54f},{0.22f,0.70f},{0.38f,0.80f}
      });
    }
    paintMap();
  }

  void bakePath(float[][] pts) {
    int m = pts.length;
    float[][] tmp = new float[m * 4][2];
    int n = 0;
    for (int i = 0; i < m; i++) {
      float[] p0 = pts[(i - 1 + m) % m], p1 = pts[i], p2 = pts[(i + 1) % m], p3 = pts[(i + 2) % m];
      for (int s = 0; s < 4; s++) {
        float t = s / 4f, t2 = t * t, t3 = t2 * t;
        tmp[n][0] = 0.5f * ((2 * p1[0]) + (-p0[0] + p2[0]) * t + (2 * p0[0] - 5 * p1[0] + 4 * p2[0] - p3[0]) * t2 + (-p0[0] + 3 * p1[0] - 3 * p2[0] + p3[0]) * t3);
        tmp[n][1] = 0.5f * ((2 * p1[1]) + (-p0[1] + p2[1]) * t + (2 * p0[1] - 5 * p1[1] + 4 * p2[1] - p3[1]) * t2 + (-p0[1] + 3 * p1[1] - 3 * p2[1] + p3[1]) * t3);
        n++;
      }
    }
    pathN = n; pathX = new float[n]; pathY = new float[n];
    for (int i = 0; i < n; i++) { pathX[i] = tmp[i][0]; pathY[i] = tmp[i][1]; }
    boostN = 4; boostX = new float[boostN]; boostY = new float[boostN];
    int[] bi = {8, 20, 32, 40};
    for (int i = 0; i < boostN; i++) {
      int idx = bi[i] % pathN;
      boostX[i] = pathX[idx]; boostY[i] = pathY[idx];
    }
    boxN = 6; boxX = new float[boxN]; boxY = new float[boxN]; boxAlive = new boolean[boxN];
    int[] xi = {5, 14, 22, 28, 36, 44};
    for (int i = 0; i < boxN; i++) {
      int idx = xi[i] % pathN;
      boxX[i] = pathX[idx]; boxY[i] = pathY[idx]; boxAlive[i] = true;
    }
  }

  void paintMap() {
    mapBmp = Bitmap.createBitmap(MAP, MAP, Bitmap.Config.ARGB_8888);
    mapPix = new int[MAP * MAP];
    // grass + noise
    for (int y = 0; y < MAP; y++) for (int x = 0; x < MAP; x++) {
      int n = (rng.nextInt(17) - 8);
      int r = clamp(grassR + n, 0, 255), g = clamp(grassG + n, 0, 255), b = clamp(grassB + n, 0, 255);
      mapPix[y * MAP + x] = 0xFF000000 | (r << 16) | (g << 8) | b;
    }
    // water
    if (trackTheme == 1) {
      fillEllipse(0.22f, 0.55f, 0.14f, 0.22f, 0xFF285A82);
      fillEllipse(0.78f, 0.40f, 0.12f, 0.18f, 0xFF285A82);
    } else if (trackTheme == 2) {
      fillRect(0, 0.02f, 1f, 0.12f, 0xFF23374B);
      fillRect(0.88f, 0.1f, 0.12f, 0.8f, 0xFF23374B);
    } else {
      fillEllipse(0.72f, 0.22f, 0.10f, 0.08f, 0xFF285A8C);
    }
    // road ribbon
    float roadW = 0.075f;
    for (int i = 0; i < pathN; i++) {
      float ax = pathX[i], ay = pathY[i];
      float bx = pathX[(i + 1) % pathN], by = pathY[(i + 1) % pathN];
      stampRoad(ax, ay, bx, by, roadW, 0xFF3A3A40);
      // kerbs
      float ang = (float) Math.atan2(by - ay, bx - ax);
      float nx = -(float) Math.sin(ang), ny = (float) Math.cos(ang);
      int kerb = ((i * 3) & 1) == 0 ? 0xFFE8E8E8 : 0xFFD03030;
      stampRoad(ax + nx * 0.078f, ay + ny * 0.078f, bx + nx * 0.078f, by + ny * 0.078f, 0.01f, kerb);
      stampRoad(ax - nx * 0.078f, ay - ny * 0.078f, bx - nx * 0.078f, by - ny * 0.078f, 0.01f, kerb);
    }
    // center line dashes
    for (int i = 0; i < pathN; i += 2) {
      float ax = pathX[i], ay = pathY[i];
      float bx = pathX[(i + 1) % pathN], by = pathY[(i + 1) % pathN];
      stampRoad(ax, ay, bx, by, 0.004f, 0xFFD8C84A);
    }
    // boost chevrons markers
    for (int i = 0; i < boostN; i++) {
      int cx = (int) (boostX[i] * MAP), cy = (int) (boostY[i] * MAP);
      for (int dy = -4; dy <= 4; dy++) for (int dx = -6; dx <= 6; dx++) {
        int xx = cx + dx, yy = cy + dy;
        if (xx >= 0 && yy >= 0 && xx < MAP && yy < MAP) mapPix[yy * MAP + xx] = 0xFF3AD0FF;
      }
    }
    // start checkers
    float ang0 = (float) Math.atan2(pathY[1] - pathY[0], pathX[1] - pathX[0]);
    float snx = -(float) Math.sin(ang0), sny = (float) Math.cos(ang0);
    for (int k = -6; k <= 6; k++) for (int r = 0; r < 3; r++) {
      int cx = (int) ((pathX[0] + snx * k * 0.01f - (float) Math.cos(ang0) * r * 0.01f) * MAP);
      int cy = (int) ((pathY[0] + sny * k * 0.01f - (float) Math.sin(ang0) * r * 0.01f) * MAP);
      if (cx >= 0 && cy >= 0 && cx < MAP && cy < MAP)
        mapPix[cy * MAP + cx] = (((k + r) & 1) == 0) ? 0xFF111111 : 0xFFEEEEEE;
    }
    // subtle tarmac grain
    for (int y = 0; y < MAP; y++) for (int x = 0; x < MAP; x++) {
      int col = mapPix[y * MAP + x];
      if ((col & 0xFFFFFF) == 0x3A3A40) {
        int n = ((x * 7 + y * 13 + (x * y) % 5) % 9) - 4;
        int r = clamp(((col >> 16) & 255) + n, 0, 255), g = clamp(((col >> 8) & 255) + n, 0, 255), b = clamp((col & 255) + n, 0, 255);
        mapPix[y * MAP + x] = 0xFF000000 | (r << 16) | (g << 8) | b;
      }
    }
    buildProps();
    mapBmp.setPixels(mapPix, 0, MAP, 0, 0, MAP, MAP);
  }

  void fillEllipse(float cx, float cy, float rx, float ry, int col) {
    int x0 = (int) ((cx - rx) * MAP), x1 = (int) ((cx + rx) * MAP);
    int y0 = (int) ((cy - ry) * MAP), y1 = (int) ((cy + ry) * MAP);
    for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) {
      if (x < 0 || y < 0 || x >= MAP || y >= MAP) continue;
      float dx = (x / (float) MAP - cx) / rx, dy = (y / (float) MAP - cy) / ry;
      if (dx * dx + dy * dy <= 1f) mapPix[y * MAP + x] = col;
    }
  }
  void fillRect(float x, float y, float w, float h, int col) {
    int x0 = (int) (x * MAP), y0 = (int) (y * MAP), x1 = (int) ((x + w) * MAP), y1 = (int) ((y + h) * MAP);
    for (int yy = y0; yy < y1; yy++) for (int xx = x0; xx < x1; xx++) {
      if (xx >= 0 && yy >= 0 && xx < MAP && yy < MAP) mapPix[yy * MAP + xx] = col;
    }
  }
  void stampRoad(float ax, float ay, float bx, float by, float halfW, int col) {
    float dx = bx - ax, dy = by - ay;
    float len = (float) Math.hypot(dx, dy); if (len < 1e-5f) return;
    int steps = Math.max(2, (int) (len * MAP));
    for (int s = 0; s <= steps; s++) {
      float t = s / (float) steps;
      float px = ax + dx * t, py = ay + dy * t;
      int rad = Math.max(1, (int) (halfW * MAP));
      int cx = (int) (px * MAP), cy = (int) (py * MAP);
      for (int yy = cy - rad; yy <= cy + rad; yy++) for (int xx = cx - rad; xx <= cx + rad; xx++) {
        if (xx < 0 || yy < 0 || xx >= MAP || yy >= MAP) continue;
        if ((xx - cx) * (xx - cx) + (yy - cy) * (yy - cy) <= rad * rad) mapPix[yy * MAP + xx] = col;
      }
    }
  }

  static int clamp(int v, int a, int b) { return v < a ? a : Math.min(v, b); }
  static float clamp(float v, float a, float b) { return v < a ? a : Math.min(v, b); }
  static float angDiff(float a, float b) {
    float d = b - a; while (d > Math.PI) d -= (float) (Math.PI * 2); while (d < -Math.PI) d += (float) (Math.PI * 2); return d;
  }

  /* ---------------- race setup ---------------- */

  void buildProps() {
    int want = pathN / 2;
    propX = new float[want]; propY = new float[want]; propKind = new int[want];
    propN = 0;
    for (int i = 1; i < pathN && propN < want; i += 2) {
      float ax = pathX[i], ay = pathY[i];
      float bx = pathX[(i + 1) % pathN], by = pathY[(i + 1) % pathN];
      float ang = (float) Math.atan2(by - ay, bx - ax);
      float nx = -(float) Math.sin(ang), ny = (float) Math.cos(ang);
      float side = ((i / 2) & 1) == 0 ? 1f : -1f;
      float off = 0.115f;
      propX[propN] = ax + nx * side * off; propY[propN] = ay + ny * side * off;
      int m = (i / 2) % 3;
      if (trackTheme == 1) propKind[propN] = m == 2 ? 2 : 0;
      else if (trackTheme == 0) propKind[propN] = m == 0 ? 1 : (m == 1 ? 2 : 0);
      else propKind[propN] = m == 1 ? 0 : (m == 0 ? 1 : 2);
      propN++;
    }
  }

  void startSelect() { screen = 1; layoutButtons(); audio.beep(520, 80, 0.12f); }

  void startCountdown() {
    buildTrack(selTrack);
    setupKarts();
    screen = 2; countdown = 3; countAt = SystemClock.uptimeMillis();
    audio.sfx("countdown");
  }

  void setupKarts() {
    for (int i = 0; i < 6; i++) {
      Kart k = new Kart();
      karts[i] = k;
      int grid = (i + pathN - 2 - i) % pathN;
      // start just behind start line, staggered
      int idx = (pathN - 6 + i) % pathN; // player starts at the back of the grid
      k.x = pathX[idx]; k.y = pathY[idx];
      float ang = (float) Math.atan2(pathY[(idx + 1) % pathN] - k.y, pathX[(idx + 1) % pathN] - k.x);
      k.a = ang;
      // offset sideways
      float nx = -(float) Math.sin(ang), ny = (float) Math.cos(ang);
      k.x += nx * ((i % 2 == 0) ? -0.02f : 0.02f);
      k.y += ny * ((i % 2 == 0) ? -0.02f : 0.02f);
      k.speed = 0; k.lap = 0; k.checkpoint = 0; k.progress = 0; k.finished = false;
      k.item = -1; k.stun = 0; k.shield = 0; k.turbo = 0; k.spark = 0; k.drift = 0; k.driftBoost = 0;
      if (i == 0) {
        k.ai = false; k.name = racerNames[selRacer];
        k.color = racerCols[selRacer]; k.accent = racerAcc[selRacer];
        k.spdStat = racerStats[selRacer][0]; k.accStat = racerStats[selRacer][1]; k.hanStat = racerStats[selRacer][2];
        player = k;
      } else {
        k.ai = true;
        int ri = (selRacer + i) % 4;
        k.name = racerNames[ri] + " AI";
        k.color = racerCols[ri]; k.accent = racerAcc[ri];
        k.spdStat = racerStats[ri][0] * (0.92f + rng.nextFloat() * 0.1f);
        k.accStat = racerStats[ri][1]; k.hanStat = racerStats[ri][2];
      }
    }
    raceTime = 0; finishAt = 0;
  }

  int nearestIdx(float x, float y) {
    int best = 0; float bd = 1e9f;
    for (int i = 0; i < pathN; i++) {
      float dx = pathX[i] - x, dy = pathY[i] - y;
      float d = dx * dx + dy * dy;
      if (d < bd) { bd = d; best = i; }
    }
    return best;
  }

  float roadDist(float x, float y) {
    int i = nearestIdx(x, y);
    float dx = pathX[i] - x, dy = pathY[i] - y;
    return (float) Math.hypot(dx, dy);
  }

  boolean onBoost(float x, float y) {
    for (int i = 0; i < boostN; i++) {
      float dx = boostX[i] - x, dy = boostY[i] - y;
      if (dx * dx + dy * dy < 0.004f) return true;
    }
    return false;
  }

  /* ---------------- update ---------------- */
  void update(float dt) {
    if (screen == 2) {
      long now = SystemClock.uptimeMillis();
      int left = 3 - (int) ((now - countAt) / 800);
      if (left != countdown && left >= 0) { countdown = left; if (countdown > 0) audio.sfx("countdown"); }
      if (now - countAt > 2400) { screen = 3; raceStart = now; audio.sfx("go"); }
      return;
    }
    if (screen != 3) return;
    raceTime = (SystemClock.uptimeMillis() - raceStart) / 1000f;

    float steerIn = axisSteer;
    if (keyL || touchL) steerIn -= 1f;
    if (keyR || touchR) steerIn += 1f;
    steerIn = clamp(steerIn, -1f, 1f);
    boolean brake = keyBrake || touchBrake;
    boolean drift = keyDrift || touchDrift;
    // auto-gas ON by default
    float gas = brake ? -0.7f : 1f;

    for (int i = 0; i < 6; i++) {
      Kart k = karts[i];
      if (k.finished) continue;
      if (k.stun > 0) { k.stun -= dt; k.speed *= 0.9f; continue; }

      float steer = k.ai ? aiSteer(k) : steerIn;
      k.steer += (steer - k.steer) * Math.min(1f, dt * 8f);
      boolean kDrift = k.ai ? aiDrift(k, steer) : drift;
      float kGas = k.ai ? 1f : gas;
      if (k.ai && rng.nextFloat() < 0.002f && k.item >= 0) useItem(k);

      float maxSpd = 0.22f * k.spdStat;
      float acc = 0.35f * k.accStat;
      float hand = 2.6f * k.hanStat;

      if (k.turbo > 0) { k.turbo -= dt; maxSpd *= 1.35f; acc *= 1.3f; }
      if (onBoost(k.x, k.y)) { k.speed = Math.max(k.speed, maxSpd * 1.15f); if (!k.ai) audio.sfx("boost"); }

      // surface
      float rd = roadDist(k.x, k.y);
      float surface = 1f;
      if (rd > 0.09f) surface = 0.45f; // grass
      else if (rd > 0.075f) surface = 0.75f; // kerb

      if (kGas >= 0) k.speed += acc * kGas * dt * surface;
      else k.speed += acc * kGas * dt * 1.4f;
      k.speed = clamp(k.speed, -maxSpd * 0.35f, maxSpd * surface + (k.turbo > 0 ? 0.05f : 0));

      // drift mini-turbo
      if (kDrift && Math.abs(steer) > 0.2f && k.speed > maxSpd * 0.4f) {
        k.drift += dt;
        k.a += steer * hand * 0.7f * dt;
        k.speed *= (1f - 0.15f * dt);
        if (k.drift > 1.1f) { k.spark = 2; k.driftBoost = 0.55f; }
        else if (k.drift > 0.45f) { k.spark = 1; k.driftBoost = 0.3f; }
        else k.spark = 0;
        if (!k.ai && (int) (k.drift * 10) % 4 == 0) audio.sfx("drift");
      } else {
        if (k.driftBoost > 0 && k.drift > 0.45f) {
          k.turbo = Math.max(k.turbo, k.driftBoost);
          if (!k.ai) audio.sfx("boost");
        }
        k.drift = 0; k.driftBoost = 0; k.spark = 0;
        k.a += steer * hand * dt * (0.6f + 0.4f * (k.speed / Math.max(0.01f, maxSpd)));
      }

      // friction
      k.speed *= (1f - 0.35f * dt * (surface < 1 ? 1.4f : 1f));

      k.x += (float) Math.cos(k.a) * k.speed * dt;
      k.y += (float) Math.sin(k.a) * k.speed * dt;
      k.x = (k.x % 1f + 1f) % 1f;
      k.y = (k.y % 1f + 1f) % 1f;

      if (k.shield > 0) k.shield -= dt;

      // checkpoints / laps
      int ni = nearestIdx(k.x, k.y);
      float prog = ni / (float) pathN;
      // crossed start
      if (k.checkpoint > pathN * 0.7f && ni < pathN * 0.15f) {
        k.lap++;
        k.checkpoint = ni;
        if (!k.ai) audio.sfx("lap");
        if (k.lap >= LAPS) {
          k.finished = true; k.speed = 0;
          if (finishAt == 0) finishAt = SystemClock.uptimeMillis();
        }
      } else if (ni > k.checkpoint) k.checkpoint = ni;
      k.progress = k.lap + prog;

      // item boxes
      for (int b = 0; b < boxN; b++) if (boxAlive[b]) {
        float dx = boxX[b] - k.x, dy = boxY[b] - k.y;
        if (dx * dx + dy * dy < 0.0025f) {
          boxAlive[b] = false;
          if (k.item < 0) {
            k.item = rng.nextInt(5);
            if (!k.ai) audio.sfx("item");
          }
        }
      }

      // thistle hazards
      for (int t = thistles.size() - 1; t >= 0; t--) {
        float[] h = thistles.get(t);
        h[2] -= dt;
        if (h[2] <= 0) { thistles.remove(t); continue; }
        float dx = h[0] - k.x, dy = h[1] - k.y;
        if (dx * dx + dy * dy < 0.0022f) {
          if (k.shield > 0) { k.shield = 0; thistles.remove(t); }
          else { k.stun = 0.9f; k.speed *= 0.2f; if (!k.ai) audio.sfx("hit"); thistles.remove(t); }
        }
      }
    }

    // curling stones
    for (int s = stones.size() - 1; s >= 0; s--) {
      float[] p = stones.get(s);
      p[3] -= dt;
      p[0] += (float) Math.cos(p[2]) * 0.35f * dt;
      p[1] += (float) Math.sin(p[2]) * 0.35f * dt;
      if (p[3] <= 0 || roadDist(p[0], p[1]) > 0.12f) {
        // bounce off rough
        if (roadDist(p[0], p[1]) > 0.1f) p[2] += 0.8f;
        if (p[3] <= 0) { stones.remove(s); continue; }
      }
      for (int i = 0; i < 6; i++) {
        Kart k = karts[i];
        float dx = p[0] - k.x, dy = p[1] - k.y;
        if (dx * dx + dy * dy < 0.0025f) {
          if (k.shield > 0) k.shield = 0;
          else { k.stun = 1.0f; k.speed = 0; if (!k.ai) audio.sfx("hit"); }
          stones.remove(s); break;
        }
      }
    }

    // respawn boxes slowly
    for (int b = 0; b < boxN; b++) if (!boxAlive[b] && rng.nextFloat() < 0.002f) boxAlive[b] = true;

    // player item
    if (!player.finished && (keyItem || touchItem) && player.item >= 0) {
      useItem(player); keyItem = false; touchItem = false;
    }
    keyItem = false;

    // places
    Kart[] order = karts.clone();
    java.util.Arrays.sort(order, (a, b2) -> Float.compare(b2.progress, a.progress));
    for (int i = 0; i < 6; i++) order[i].place = i;

    if (player != null) audio.setEngine(clamp(Math.abs(player.speed) / 0.22f, 0f, 1f));

    // finish when player done or all done
    int done = 0; for (Kart k : karts) if (k.finished) done++;
    if (player.finished && SystemClock.uptimeMillis() - finishAt > 1500) screen = 4;
    else if (done == 6) screen = 4;
  }

  float aiSteer(Kart k) {
    int look = (nearestIdx(k.x, k.y) + 4) % pathN;
    float tx = pathX[look], ty = pathY[look];
    float want = (float) Math.atan2(ty - k.y, tx - k.x);
    float d = angDiff(k.a, want);
    // rubber band
    float lead = player.progress - k.progress;
    if (lead > 0.4f) k.turbo = Math.max(k.turbo, 0.2f);
    return clamp(d * 1.8f, -1f, 1f);
  }
  boolean aiDrift(Kart k, float steer) {
    return Math.abs(steer) > 0.55f && k.speed > 0.1f;
  }

  void useItem(Kart k) {
    int it = k.item; k.item = -1;
    if (it == 0) { k.turbo = 1.2f; if (!k.ai) audio.sfx("boost"); } // Turbo Surge
    else if (it == 1) { // Thistle Trap
      thistles.add(new float[]{k.x - (float) Math.cos(k.a) * 0.04f, k.y - (float) Math.sin(k.a) * 0.04f, 8f});
    } else if (it == 2) { // Curling Stone
      stones.add(new float[]{k.x + (float) Math.cos(k.a) * 0.05f, k.y + (float) Math.sin(k.a) * 0.05f, k.a, 3.5f});
    } else if (it == 3) { k.shield = 3.5f; if (!k.ai) audio.sfx("item"); } // Tartan Shield
    else if (it == 4) { // Storm Bolt — zap leaders
      for (Kart o : karts) if (o != k && o.progress > k.progress) {
        if (o.shield > 0) o.shield = 0; else { o.stun = 1.2f; o.speed *= 0.15f; }
      }
      if (!k.ai) audio.sfx("hit");
    }
  }


  /* ---------------- Mode-7 render (camera behind the player kart) ---------------- */
  static final float CAM_BACK = 0.034f;
  Bitmap frameBmp;
  int[] framePix;
  int frameW, frameH;
  float camX, camY, camA, camCos, camSin, horizonY, focalPx, viewK;

  void ensureFrame() {
    if (frameBmp == null || frameW != vw || frameH != vh) {
      frameW = vw; frameH = vh;
      framePix = new int[vw * vh];
      frameBmp = Bitmap.createBitmap(vw, vh, Bitmap.Config.ARGB_8888);
    }
  }

  void setupCamera() {
    camA = player.a;
    camCos = (float) Math.cos(camA); camSin = (float) Math.sin(camA);
    camX = player.x - camCos * CAM_BACK;
    camY = player.y - camSin * CAM_BACK;
    horizonY = vh * 0.36f;
    // Vertical: player ground contact lands at 78% of screen height.
    focalPx = (vh * 0.78f - horizonY) * CAM_BACK;
    if (player.turbo > 0) focalPx *= 0.96f;
    // Horizontal zoom independent so the road fills the foreground.
    viewK = CAM_BACK * vw * 3.2f;
  }

  // returns {sx, sy, fwd} or null if behind camera / too far
  float[] projectW(float x, float y) {
    float dx = x - camX, dy = y - camY;
    if (dx > 0.5f) dx -= 1f; if (dx < -0.5f) dx += 1f;
    if (dy > 0.5f) dy -= 1f; if (dy < -0.5f) dy += 1f;
    float fwd = dx * camCos + dy * camSin;
    float side = -dx * camSin + dy * camCos;
    if (fwd < 0.006f || fwd > 1.6f) return null;
    float sx = vw * 0.5f + side * viewK / fwd;
    float sy = horizonY + focalPx / fwd;
    return new float[]{sx, sy, fwd};
  }

  void renderGround() {
    int hz = (int) horizonY;
    // sky gradient
    for (int y = 0; y < hz; y++) {
      float t = y / (float) Math.max(1, hz);
      int r = (int) lerp(skyR * 0.55f, skyR, t);
      int g = (int) lerp(skyG * 0.70f, Math.min(255, skyG + 25), t);
      int b = (int) lerp(Math.min(255, skyB * 0.92f), Math.min(255, skyB + 18), t);
      int col = 0xFF000000 | (r << 16) | (g << 8) | b;
      int row = y * vw;
      for (int x = 0; x < vw; x++) framePix[row + x] = col;
    }
    float half = vw * 0.5f;
    for (int sy = hz; sy < vh; sy++) {
      float dyv = sy - horizonY + 0.5f;
      float dist = focalPx / dyv;
      float span = dist / viewK; // world units per screen pixel
      float fx = camX + camCos * dist, fy = camY + camSin * dist;
      // screen right = (-sin, cos)
      float rx = -camSin * span, ry = camCos * span;
      float wx = fx - rx * half, wy = fy - ry * half;
      int row = sy * vw;
      for (int sx = 0; sx < vw; sx++) {
        float u = wx - (float) Math.floor(wx);
        float v = wy - (float) Math.floor(wy);
        int mx = (int) (u * MAP), my = (int) (v * MAP);
        if (mx >= MAP) mx = MAP - 1; if (my >= MAP) my = MAP - 1;
        framePix[row + sx] = mapPix[my * MAP + mx];
        wx += rx; wy += ry;
      }
    }
    frameBmp.setPixels(framePix, 0, vw, 0, 0, vw, vh);
  }

  public void renderFrame(Canvas c) {
    if (screen == 0) { drawTitle(c); return; }
    if (screen == 1) { drawSelect(c); return; }
    if (mapBmp == null || player == null) { c.drawColor(0xFF0A1020); return; }

    ensureFrame();
    setupCamera();
    renderGround();
    c.drawBitmap(frameBmp, 0, 0, null);
    drawSkyline(c);

    ArrayList<float[]> sprites = new ArrayList<>();
    for (int i = 0; i < 6; i++) {
      Kart k = karts[i];
      float[] p = projectW(k.x, k.y);
      if (p != null) sprites.add(new float[]{p[0], p[1], p[2], i, 0});
    }
    for (int b = 0; b < boxN; b++) if (boxAlive[b]) {
      float[] p = projectW(boxX[b], boxY[b]);
      if (p != null) sprites.add(new float[]{p[0], p[1], p[2], b, 1});
    }
    for (float[] h : thistles) {
      float[] p = projectW(h[0], h[1]);
      if (p != null) sprites.add(new float[]{p[0], p[1], p[2], 0, 2});
    }
    for (float[] s : stones) {
      float[] p = projectW(s[0], s[1]);
      if (p != null) sprites.add(new float[]{p[0], p[1], p[2], 0, 3});
    }
    for (int i = 0; i < propN; i++) {
      float[] p = projectW(propX[i], propY[i]);
      if (p != null) sprites.add(new float[]{p[0], p[1], p[2], i, 4});
    }
    {
      float[] p = projectW(pathX[0], pathY[0]);
      if (p != null) sprites.add(new float[]{p[0], p[1], p[2], 0, 5});
    }
    // far first
    sprites.sort((a, b2) -> Float.compare(b2[2], a[2]));
    for (float[] s : sprites) {
      int kind = (int) s[4];
      if (kind == 0) drawKart(c, karts[(int) s[3]], s[0], s[1], s[2]);
      else if (kind == 1) drawBox(c, s[0], s[1], s[2]);
      else if (kind == 2) drawThistle(c, s[0], s[1], s[2]);
      else if (kind == 3) drawStone(c, s[0], s[1], s[2]);
      else if (kind == 4) drawProp(c, (int) s[3], s[0], s[1], s[2]);
      else drawGantry(c, s[0], s[1], s[2]);
    }

    if (screen == 2) drawCountdown(c);
    if (screen == 3 || screen == 2) { drawHud(c); drawTouch(c); }
    if (screen == 4) { drawHud(c); drawFinish(c); }
  }

  float lerp(float a, float b, float t) { return a + (b - a) * t; }

  float spriteScale(float fwd) { return viewK / Math.max(0.004f, fwd); }

  void drawSkyline(Canvas c) {
    paint.setStyle(Paint.Style.FILL);
    int base = (int) horizonY + 1;
    if (horizonY < 1f) { base = vh / 2; }
    float u = vh / 540f;
    // parallax shift with heading
    float shift = -camA / (float) (Math.PI * 2) * vw * 1.5f;
    shift = shift % vw; if (shift > 0) shift -= vw;

    // cube clouds
    long tm = SystemClock.uptimeMillis();
    for (int i = 0; i < 6; i++) {
      float x = ((tm / 60f + i * 230) % (vw + 160)) - 80;
      float y = 18 + (i * 29) % Math.max(20, (int) (base * 0.45f));
      float s = (14 + (i % 3) * 6) * u;
      paint.setColor(0x66FFFFFF); c.drawRect(x + 3, y + 3, x + s * 3 + 3, y + s + 3, paint);
      paint.setColor(0xF2FFFFFF); c.drawRect(x, y, x + s * 3, y + s, paint);
      paint.setColor(0xFFFFFFFF); c.drawRect(x + s * 0.8f, y - s * 0.6f, x + s * 2.1f, y, paint);
      paint.setColor(0xFFDCE8F4); c.drawRect(x, y + s * 0.75f, x + s * 3, y + s, paint);
    }

    for (int rep = 0; rep < 2; rep++) {
      float ox = shift + rep * vw;
      c.save(); c.translate(ox, 0);
      if (trackTheme == 0) { // Dalmuir towers
        // distant hills behind
        paint.setColor(0xFF7E9A78);
        Path hills = new Path(); hills.moveTo(0, base);
        for (int i = 0; i <= 8; i++) hills.lineTo(i * vw / 8f, base - (18 + (i * 37) % 26) * u);
        hills.lineTo(vw, base); hills.close(); c.drawPath(hills, paint);
        float[] xs = {0.04f, 0.17f, 0.30f, 0.47f, 0.63f, 0.80f, 0.93f};
        for (int i = 0; i < xs.length; i++) {
          float x = xs[i] * vw, w = 30 * u;
          float h = (64 + (i * 19) % 38) * u;
          paint.setColor(0xFF8C98A4); c.drawRect(x, base - h, x + w, base, paint);
          paint.setColor(0xFF6E7A86); c.drawRect(x + w * 0.78f, base - h, x + w, base, paint);
          paint.setColor(0xFF9A4E36); c.drawRect(x - 2 * u, base - 14 * u, x + w + 2 * u, base, paint); // brick base
          paint.setColor(0xFFB5654A);
          for (int by = 0; by < 3; by++) c.drawRect(x - 2 * u, base - (12 - by * 4) * u, x + w + 2 * u, base - (11 - by * 4) * u, paint);
          for (int row = 0; row < 12; row++) {
            float wy = base - h + (6 + row * 4.6f) * u;
            if (wy > base - 18 * u) break;
            for (int col = 0; col < 3; col++) {
              boolean lit = ((i * 7 + row * 3 + col) % 4) == 0;
              paint.setColor(lit ? 0xFFFFE39A : 0xFFCFE8FF);
              float wx = x + (4 + col * 8) * u;
              c.drawRect(wx, wy, wx + 5 * u, wy + 2.6f * u, paint);
            }
          }
        }
        // town blocks
        paint.setColor(0xFF7A6A60);
        for (int i = 0; i < 10; i++) c.drawRect(i * vw / 10f + 40 * u, base - 12 * u, i * vw / 10f + 70 * u, base, paint);
      } else if (trackTheme == 1) { // Highland hills
        paint.setColor(0xFF5E7C8C);
        Path m = new Path(); m.moveTo(-20, base); m.lineTo(vw * 0.22f, base - 120 * u); m.lineTo(vw * 0.46f, base); m.close(); c.drawPath(m, paint);
        m = new Path(); m.moveTo(vw * 0.35f, base); m.lineTo(vw * 0.62f, base - 150 * u); m.lineTo(vw * 0.95f, base); m.close(); c.drawPath(m, paint);
        paint.setColor(0xFFE8F0F8);
        m = new Path(); m.moveTo(vw * 0.62f, base - 150 * u); m.lineTo(vw * 0.56f, base - 118 * u); m.lineTo(vw * 0.66f, base - 124 * u); m.close(); c.drawPath(m, paint);
        paint.setColor(0xFF3F6A50);
        m = new Path(); m.moveTo(0, base); m.lineTo(vw * 0.3f, base - 60 * u); m.lineTo(vw * 0.6f, base); m.close(); c.drawPath(m, paint);
        paint.setColor(0xFF2E6E9E); c.drawRect(0, base - 8 * u, vw, base, paint);
        paint.setColor(0x88DFF4FF);
        for (int i = 0; i < 12; i++) c.drawRect(i * vw / 12f, base - (6 - (i % 2) * 3) * u, i * vw / 12f + 26 * u, base - (5 - (i % 2) * 3) * u, paint);
      } else { // shipyard cranes
        paint.setColor(0xFF5A6670);
        for (int i = 0; i < 8; i++) c.drawRect(i * vw / 8f, base - (16 + (i % 3) * 8) * u, i * vw / 8f + vw / 12f, base, paint);
        paint.setStrokeWidth(4 * u); paint.setColor(0xFFE0B040); paint.setStyle(Paint.Style.STROKE);
        for (int i = 0; i < 4; i++) {
          float x = vw * (0.12f + i * 0.25f);
          c.drawLine(x, base, x, base - 110 * u, paint);
          c.drawLine(x - 30 * u, base - 104 * u, x + 70 * u, base - 104 * u, paint);
          c.drawLine(x + 55 * u, base - 104 * u, x + 55 * u, base - 70 * u, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF2A3E50); c.drawRect(0, base - 6 * u, vw, base, paint);
      }
      c.restore();
    }
    // horizon haze line
    paint.setColor(0x33000000); c.drawRect(0, base - 1, vw, base + 1, paint);
  }

  int driverKind(Kart k) {
    String n = k.name == null ? "" : k.name;
    if (n.startsWith("Frankie")) return 0;
    if (n.startsWith("Highland")) return 1;
    if (n.startsWith("Loch")) return 2;
    return 3;
  }

  void rect(Canvas c, float x0, float y0, float x1, float y1, int col) {
    paint.setStyle(Paint.Style.FILL); paint.setColor(col);
    c.drawRect(x0, y0, x1, y1, paint);
  }

  /* Rear-view blocky kart + driver. Ground contact at (sx, sy). */
  void drawKart(Canvas c, Kart k, float sx, float sy, float fwd) {
    float s = spriteScale(fwd) * 0.020f; // half kart width in px
    if (s < 2f) return;
    if (s > vw * 0.25f) s = vw * 0.25f;
    int kind = driverKind(k);
    long tm = SystemClock.uptimeMillis();
    float bounce = (float) Math.sin(tm / 70.0 + k.x * 300) * s * 0.025f * clamp(Math.abs(k.speed) / 0.15f, 0f, 1f);
    float lean = clamp(k.steer, -1f, 1f);
    if (k.drift > 0.05f) lean *= 1.3f;
    lean = clamp(lean, -1f, 1f);

    c.save();
    c.translate(sx, sy);

    // soft grounded shadow
    paint.setColor(0x33000000); c.drawOval(new RectF(-s * 1.35f, -s * 0.22f, s * 1.35f, s * 0.26f), paint);
    paint.setColor(0x55000000); c.drawOval(new RectF(-s * 1.15f, -s * 0.16f, s * 1.15f, s * 0.18f), paint);

    c.translate(0, bounce);
    // drift slide: body turns slightly
    c.rotate(lean * 4f);

    // rear wheels (chunky), front wheels peeking out, turn with steering
    float wTurn = lean * s * 0.08f;
    float[] wx = {-s * 1.02f, s * 1.02f};
    for (int i = 0; i < 2; i++) {
      float x = wx[i];
      rect(c, x - s * 0.22f + wTurn * 0.3f, -s * 0.62f, x + s * 0.22f + wTurn * 0.3f, -s * 0.02f, 0xFF15151A);
      rect(c, x - s * 0.10f + wTurn * 0.3f, -s * 0.46f, x + s * 0.10f + wTurn * 0.3f, -s * 0.18f, 0xFFB8BEC8);
      rect(c, x - s * 0.04f + wTurn * 0.3f, -s * 0.38f, x + s * 0.04f + wTurn * 0.3f, -s * 0.26f, 0xFF5A606A);
      // tread marks
      rect(c, x - s * 0.22f, -s * 0.56f, x + s * 0.22f, -s * 0.52f, 0xFF2A2A30);
      rect(c, x - s * 0.22f, -s * 0.12f, x + s * 0.22f, -s * 0.08f, 0xFF2A2A30);
    }
    // front wheels smaller, turned
    for (int i = 0; i < 2; i++) {
      float x = wx[i] * 0.92f + wTurn * 1.6f;
      rect(c, x - s * 0.12f, -s * 0.70f, x + s * 0.12f, -s * 0.40f, 0xFF15151A);
    }

    // drift sparks
    if (k.spark > 0) {
      int sc = k.spark == 1 ? 0xFF4AB4FF : 0xFFFF9A2A;
      int sc2 = k.spark == 1 ? 0xFFD8F0FF : 0xFFFFE08A;
      for (int i = 0; i < 2; i++) {
        float x = wx[i] * 1.05f;
        for (int j = 0; j < 4; j++) {
          float ph = ((tm / 40f) + j * 1.7f + i) % 4f;
          float px = x + (i == 0 ? -1 : 1) * ph * s * 0.12f - lean * s * 0.2f;
          float py = -s * 0.05f - (j % 2) * s * 0.08f - ph * s * 0.03f;
          float r = s * (0.10f - ph * 0.015f);
          paint.setColor((j & 1) == 0 ? sc : sc2);
          c.drawRect(px - r, py - r, px + r, py + r, paint);
        }
      }
    }

    int body = k.color, acc = k.accent;
    if (kind == 2) { body = 0xFF178A55; acc = 0xFF8CFFC0; }
    if (kind == 3) { body = 0xFFC9A030; acc = 0xFFD8DEE8; }

    // side pods
    rect(c, -s * 0.95f, -s * 0.50f, -s * 0.55f, -s * 0.12f, shade(body, 0.75f));
    rect(c, s * 0.55f, -s * 0.50f, s * 0.95f, -s * 0.12f, shade(body, 0.75f));
    rect(c, -s * 0.95f, -s * 0.50f, -s * 0.55f, -s * 0.44f, acc);
    rect(c, s * 0.55f, -s * 0.50f, s * 0.95f, -s * 0.44f, acc);

    // tapered chassis: rear wide, nose narrower (top)
    Path ch = new Path();
    ch.moveTo(-s * 0.78f, -s * 0.10f);
    ch.lineTo(s * 0.78f, -s * 0.10f);
    ch.lineTo(s * 0.66f, -s * 0.62f);
    ch.lineTo(s * 0.40f, -s * 0.86f);
    ch.lineTo(-s * 0.40f, -s * 0.86f);
    ch.lineTo(-s * 0.66f, -s * 0.62f);
    ch.close();
    paint.setColor(body); c.drawPath(ch, paint);
    // shading on right side
    Path sh = new Path();
    sh.moveTo(s * 0.40f, -s * 0.10f); sh.lineTo(s * 0.78f, -s * 0.10f);
    sh.lineTo(s * 0.66f, -s * 0.62f); sh.lineTo(s * 0.40f, -s * 0.86f); sh.close();
    paint.setColor(shade(body, 0.8f)); c.drawPath(sh, paint);

    // racing stripe / tartan
    if (kind == 1) {
      rect(c, -s * 0.20f, -s * 0.62f, s * 0.20f, -s * 0.10f, 0xFF143D24);
      rect(c, -s * 0.04f, -s * 0.62f, s * 0.04f, -s * 0.10f, 0xFFC43C3C);
      rect(c, -s * 0.20f, -s * 0.40f, s * 0.20f, -s * 0.34f, 0xFFC43C3C);
    } else if (kind == 2) {
      for (int i = 0; i < 4; i++) {
        float yy = -s * (0.20f + i * 0.12f);
        paint.setColor(0xFF8CFFC0);
        Path sp = new Path(); sp.moveTo(-s * 0.08f, yy); sp.lineTo(0, yy - s * 0.10f); sp.lineTo(s * 0.08f, yy); sp.close();
        c.drawPath(sp, paint);
      }
    } else {
      rect(c, -s * 0.09f, -s * 0.80f, s * 0.09f, -s * 0.10f, kind == 3 ? 0xFF3A4048 : 0xFFE8ECF2);
    }
    // rear bumper
    rect(c, -s * 0.80f, -s * 0.16f, s * 0.80f, -s * 0.08f, 0xFF2A2E36);
    // tail lights
    rect(c, -s * 0.72f, -s * 0.34f, -s * 0.52f, -s * 0.24f, 0xFFFF3030);
    rect(c, s * 0.52f, -s * 0.34f, s * 0.72f, -s * 0.24f, 0xFFFF3030);

    // twin exhausts + turbo flame
    rect(c, -s * 0.40f, -s * 0.12f, -s * 0.26f, s * 0.02f, 0xFF9AA0AA);
    rect(c, s * 0.26f, -s * 0.12f, s * 0.40f, s * 0.02f, 0xFF9AA0AA);
    if (k.turbo > 0) {
      float fl = s * (0.35f + 0.15f * (float) Math.sin(tm / 30.0));
      for (int i = 0; i < 2; i++) {
        float x = i == 0 ? -s * 0.33f : s * 0.33f;
        paint.setColor(0xFFFF7A1A);
        Path f = new Path(); f.moveTo(x - s * 0.10f, 0); f.lineTo(x, fl); f.lineTo(x + s * 0.10f, 0); f.close(); c.drawPath(f, paint);
        paint.setColor(0xFF5AC8FF);
        Path f2 = new Path(); f2.moveTo(x - s * 0.05f, 0); f2.lineTo(x, fl * 0.55f); f2.lineTo(x + s * 0.05f, 0); f2.close(); c.drawPath(f2, paint);
      }
    }

    // rear wing / spoiler
    rect(c, -s * 0.62f, -s * 0.92f, -s * 0.52f, -s * 0.56f, 0xFF20242C);
    rect(c, s * 0.52f, -s * 0.92f, s * 0.62f, -s * 0.56f, 0xFF20242C);
    rect(c, -s * 0.92f, -s * 1.02f, s * 0.92f, -s * 0.88f, shade(body, 0.7f));
    rect(c, -s * 0.92f, -s * 1.02f, s * 0.92f, -s * 0.98f, acc);
    rect(c, -s * 0.98f, -s * 1.08f, -s * 0.88f, -s * 0.84f, 0xFF20242C);
    rect(c, s * 0.88f, -s * 1.08f, s * 0.98f, -s * 0.84f, 0xFF20242C);

    // driver, leans into turns
    c.save();
    c.translate(lean * s * 0.12f, 0);
    c.rotate(lean * 9f);
    drawDriver(c, kind, s);
    c.restore();

    if (k.shield > 0) {
      paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(Math.max(2f, s * 0.06f));
      paint.setColor(0xCCB070FF);
      c.drawOval(new RectF(-s * 1.35f, -s * 2.3f, s * 1.35f, s * 0.25f), paint);
      paint.setStyle(Paint.Style.FILL);
    }
    if (k.stun > 0) {
      paint.setColor(0xFFFFE04A);
      float a0 = tm / 90f;
      for (int i = 0; i < 3; i++) {
        float a = a0 + i * 2.1f;
        float x = (float) Math.cos(a) * s * 0.5f, y = -s * 2.25f + (float) Math.sin(a) * s * 0.12f;
        c.drawRect(x - s * 0.07f, y - s * 0.07f, x + s * 0.07f, y + s * 0.07f, paint);
      }
    }
    c.restore();
  }

  void drawDriver(Canvas c, int kind, float s) {
    if (kind == 2) { // Loch Nessie: emerald blocky dragon torso, long neck, head, dorsal spikes
      rect(c, -s * 0.34f, -s * 1.25f, s * 0.34f, -s * 0.80f, 0xFF178A55);
      rect(c, -s * 0.16f, -s * 1.75f, s * 0.16f, -s * 1.20f, 0xFF1FA566);
      rect(c, -s * 0.30f, -s * 2.02f, s * 0.30f, -s * 1.70f, 0xFF22B070);
      rect(c, -s * 0.22f, -s * 1.92f, -s * 0.10f, -s * 1.82f, 0xFFFFF04A);
      rect(c, s * 0.10f, -s * 1.92f, s * 0.22f, -s * 1.82f, 0xFFFFF04A);
      for (int i = 0; i < 3; i++) {
        float yy = -s * (1.30f + i * 0.16f);
        paint.setColor(0xFFB8FFD8);
        Path sp = new Path(); sp.moveTo(s * 0.16f, yy); sp.lineTo(s * 0.34f, yy - s * 0.08f); sp.lineTo(s * 0.16f, yy - s * 0.14f); sp.close();
        c.drawPath(sp, paint);
      }
      return;
    }
    // torso
    int torso = kind == 0 ? 0xFF14141C : kind == 1 ? 0xFF2E6B3E : 0xFFB9C0CA;
    rect(c, -s * 0.36f, -s * 1.32f, s * 0.36f, -s * 0.82f, torso);
    if (kind == 0) { // black suit: white shirt + narrow tie
      rect(c, -s * 0.10f, -s * 1.32f, s * 0.10f, -s * 1.02f, 0xFFF2F2F2);
      rect(c, -s * 0.03f, -s * 1.28f, s * 0.03f, -s * 1.04f, 0xFF101018);
      rect(c, -s * 0.36f, -s * 1.32f, -s * 0.14f, -s * 1.26f, 0xFF2A2A36);
      rect(c, s * 0.14f, -s * 1.32f, s * 0.36f, -s * 1.26f, 0xFF2A2A36);
    } else if (kind == 1) { // tartan
      rect(c, -s * 0.36f, -s * 1.14f, s * 0.36f, -s * 1.08f, 0xFFC43C3C);
      rect(c, -s * 0.06f, -s * 1.32f, s * 0.06f, -s * 0.82f, 0xFFC43C3C);
      rect(c, -s * 0.36f, -s * 0.96f, s * 0.36f, -s * 0.92f, 0xFFE8D070);
    } else { // Clyde Bot panel
      rect(c, -s * 0.20f, -s * 1.22f, s * 0.20f, -s * 0.96f, 0xFFD9A828);
      rect(c, -s * 0.05f, -s * 1.14f, s * 0.05f, -s * 1.04f, 0xFF40FF90);
    }
    // arms to wheel
    rect(c, -s * 0.52f, -s * 1.26f, -s * 0.36f, -s * 0.96f, torso);
    rect(c, s * 0.36f, -s * 1.26f, s * 0.52f, -s * 0.96f, torso);

    if (kind == 3) { // robot head
      rect(c, -s * 0.28f, -s * 1.84f, s * 0.28f, -s * 1.34f, 0xFFC9A030);
      rect(c, -s * 0.22f, -s * 1.74f, s * 0.22f, -s * 1.56f, 0xFF1A2230);
      rect(c, -s * 0.16f, -s * 1.70f, -s * 0.06f, -s * 1.60f, 0xFF40E0FF);
      rect(c, s * 0.06f, -s * 1.70f, s * 0.16f, -s * 1.60f, 0xFF40E0FF);
      rect(c, -s * 0.03f, -s * 2.02f, s * 0.03f, -s * 1.84f, 0xFF8A9098);
      rect(c, -s * 0.08f, -s * 2.10f, s * 0.08f, -s * 2.00f, 0xFFFF4040);
      return;
    }
    // head
    int skin = kind == 0 ? 0xFFE0B08A : 0xFFF0C8A0;
    rect(c, -s * 0.26f, -s * 1.80f, s * 0.26f, -s * 1.32f, skin);
    if (kind == 0) { // shades + dark hair
      rect(c, -s * 0.28f, -s * 1.88f, s * 0.28f, -s * 1.68f, 0xFF1A120C);
      rect(c, -s * 0.24f, -s * 1.64f, s * 0.24f, -s * 1.52f, 0xFF0A0A10);
      rect(c, -s * 0.02f, -s * 1.62f, s * 0.02f, -s * 1.56f, 0xFF444450);
    } else { // Highland Lad: tartan cap with bobble, ginger hair
      rect(c, -s * 0.30f, -s * 1.72f, -s * 0.24f, -s * 1.44f, 0xFFD0702A);
      rect(c, s * 0.24f, -s * 1.72f, s * 0.30f, -s * 1.44f, 0xFFD0702A);
      rect(c, -s * 0.30f, -s * 1.90f, s * 0.30f, -s * 1.70f, 0xFF2E6B3E);
      rect(c, -s * 0.30f, -s * 1.82f, s * 0.30f, -s * 1.78f, 0xFFC43C3C);
      rect(c, -s * 0.06f, -s * 1.98f, s * 0.06f, -s * 1.88f, 0xFFC43C3C);
      rect(c, -s * 0.18f, -s * 1.62f, -s * 0.10f, -s * 1.55f, 0xFF203040);
      rect(c, s * 0.10f, -s * 1.62f, s * 0.18f, -s * 1.55f, 0xFF203040);
    }
  }

  static int shade(int col, float f) {
    int r = (int) (((col >> 16) & 255) * f), g = (int) (((col >> 8) & 255) * f), b = (int) ((col & 255) * f);
    return 0xFF000000 | (clamp(r, 0, 255) << 16) | (clamp(g, 0, 255) << 8) | clamp(b, 0, 255);
  }

  void drawBox(Canvas c, float sx, float sy, float dist) {
    float s = spriteScale(dist) * 0.012f;
    if (s < 2f) return;
    float bob = (float) Math.sin(SystemClock.uptimeMillis() / 180.0) * s * 0.15f;
    float cy = sy - s * 1.3f + bob;
    paint.setColor(0x44000000); c.drawOval(new RectF(sx - s, sy - s * 0.2f, sx + s, sy + s * 0.2f), paint);
    float sq = 0.55f + 0.45f * Math.abs((float) Math.cos(SystemClock.uptimeMillis() / 400.0));
    paint.setColor(0xCCFFD24A); c.drawRect(sx - s * sq, cy - s, sx + s * sq, cy + s, paint);
    paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(Math.max(1.5f, s * 0.12f)); paint.setColor(0xFFFFF4C0);
    c.drawRect(sx - s * sq, cy - s, sx + s * sq, cy + s, paint);
    paint.setStyle(Paint.Style.FILL);
    if (sq > 0.7f) {
      text.setTextAlign(Paint.Align.CENTER); text.setColor(0xFF3A2400); text.setTextSize(s * 1.5f);
      c.drawText("?", sx, cy + s * 0.52f, text);
    }
  }

  void drawThistle(Canvas c, float sx, float sy, float dist) {
    float s = spriteScale(dist) * 0.012f;
    if (s < 2f) return;
    rect(c, sx - s * 0.08f, sy - s * 0.9f, sx + s * 0.08f, sy, 0xFF2E7A34);
    paint.setColor(0xFF8A30C0);
    c.drawOval(new RectF(sx - s * 0.55f, sy - s * 1.5f, sx + s * 0.55f, sy - s * 0.6f), paint);
    paint.setColor(0xFFC070F0);
    for (int i = -2; i <= 2; i++) c.drawRect(sx + i * s * 0.18f - s * 0.04f, sy - s * 1.9f, sx + i * s * 0.18f + s * 0.04f, sy - s * 1.4f, paint);
  }

  void drawStone(Canvas c, float sx, float sy, float dist) {
    float s = spriteScale(dist) * 0.014f;
    if (s < 2f) return;
    paint.setColor(0x55000000); c.drawOval(new RectF(sx - s, sy - s * 0.2f, sx + s, sy + s * 0.2f), paint);
    paint.setColor(0xFF8A8A90); c.drawOval(new RectF(sx - s * 0.9f, sy - s * 1.0f, sx + s * 0.9f, sy), paint);
    paint.setColor(0xFFB0B0B8); c.drawOval(new RectF(sx - s * 0.35f, sy - s * 0.85f, sx + s * 0.35f, sy - s * 0.6f), paint);
  }

  void drawProp(Canvas c, int i, float sx, float sy, float fwd) {
    float s = spriteScale(fwd) * 0.03f;
    if (s < 1.5f || fwd < 0.045f || s > vh * 0.9f) return;
    int kind = propKind[i];
    paint.setColor(0x44000000); c.drawOval(new RectF(sx - s * 0.5f, sy - s * 0.1f, sx + s * 0.5f, sy + s * 0.1f), paint);
    if (kind == 0) { // blocky pine
      rect(c, sx - s * 0.10f, sy - s * 0.6f, sx + s * 0.10f, sy, 0xFF5A3A22);
      paint.setColor(0xFF1E5A2C);
      Path t = new Path(); t.moveTo(sx, sy - s * 2.2f); t.lineTo(sx - s * 0.7f, sy - s * 0.5f); t.lineTo(sx + s * 0.7f, sy - s * 0.5f); t.close(); c.drawPath(t, paint);
      paint.setColor(0xFF2A7A3A);
      t = new Path(); t.moveTo(sx, sy - s * 2.6f); t.lineTo(sx - s * 0.5f, sy - s * 1.3f); t.lineTo(sx + s * 0.5f, sy - s * 1.3f); t.close(); c.drawPath(t, paint);
    } else if (kind == 1) { // lamp post
      rect(c, sx - s * 0.06f, sy - s * 2.4f, sx + s * 0.06f, sy, 0xFF30343A);
      rect(c, sx - s * 0.22f, sy - s * 2.55f, sx + s * 0.22f, sy - s * 2.35f, 0xFFFFF0B0);
      rect(c, sx - s * 0.26f, sy - s * 2.62f, sx + s * 0.26f, sy - s * 2.52f, 0xFF30343A);
    } else { // trackside board
      rect(c, sx - s * 0.06f, sy - s * 0.6f, sx + s * 0.06f, sy, 0xFF404048);
      rect(c, sx - s * 0.9f, sy - s * 1.25f, sx + s * 0.9f, sy - s * 0.55f, 0xFF1E3A6A);
      for (int q = 0; q < 6; q++) rect(c, sx - s * 0.9f + q * s * 0.3f, sy - s * 1.25f, sx - s * 0.75f + q * s * 0.3f, sy - s * 0.55f, (q & 1) == 0 ? 0xFFFFFFFF : 0xFF1E3A6A);
      rect(c, sx - s * 0.6f, sy - s * 1.05f, sx + s * 0.6f, sy - s * 0.75f, 0xFFFFD24A);
    }
  }

  void drawGantry(Canvas c, float sx, float sy, float fwd) {
    float s = spriteScale(fwd);
    float half = 0.105f * s; // half road+kerb width
    float h = 0.075f * s;
    if (half < 4f) return;
    float post = Math.max(2f, s * 0.006f);
    rect(c, sx - half - post, sy - h, sx - half + post, sy, 0xFF30343C);
    rect(c, sx + half - post, sy - h, sx + half + post, sy, 0xFF30343C);
    float bh = s * 0.016f;
    int cols = 16, rows = 2;
    float cw = (half * 2 + post * 2) / cols, rh = bh / rows;
    for (int r = 0; r < rows; r++) for (int q = 0; q < cols; q++) {
      float x0 = sx - half - post + q * cw, y0 = sy - h - bh + r * rh;
      rect(c, x0, y0, x0 + cw + 0.5f, y0 + rh + 0.5f, ((q + r) & 1) == 0 ? 0xFF101014 : 0xFFF4F4F4);
    }
    if (half > 40f) {
      text.setTextAlign(Paint.Align.CENTER); text.setColor(0xFFFFD24A); text.setTextSize(bh * 0.9f);
    }
  }

  /* ---------------- HUD / menus ---------------- */
  void drawHud(Canvas c) {
    text.setTextAlign(Paint.Align.LEFT);
    // position
    paint.setColor(0xB0000000); c.drawRoundRect(new RectF(12, 12, 150, 64), 12, 12, paint);
    text.setColor(Color.WHITE); text.setTextSize(34);
    c.drawText(ORD[player.place].toUpperCase() + " / 6", 24, 50, text);
    text.setTextSize(26);
    // lap
    paint.setColor(0x99000000); c.drawRoundRect(new RectF(vw * 0.5f - 70, 12, vw * 0.5f + 70, 56), 12, 12, paint);
    text.setTextAlign(Paint.Align.CENTER); text.setTextSize(22);
    c.drawText("LAP " + Math.min(LAPS, player.lap + 1) + "/" + LAPS, vw * 0.5f, 42, text);
    // timer
    paint.setColor(0x99000000); c.drawRoundRect(new RectF(vw - 150, 12, vw - 120, 12), 12, 12, paint);
    c.drawRoundRect(new RectF(vw - 200, 12, vw - 120, 56), 12, 12, paint);
    text.setTextAlign(Paint.Align.RIGHT); text.setTextSize(20);
    int t = (int) (raceTime * 100);
    c.drawText(String.format("%d:%02d.%02d", t / 6000, (t / 100) % 60, t % 100), vw - 130, 42, text);
    // item slot
    paint.setColor(0xCC000000); paint.setStyle(Paint.Style.FILL);
    c.drawRoundRect(new RectF(vw - 196, 68, vw - 126, 138), 14, 14, paint);
    paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(3); paint.setColor(0xFFFFD24A);
    c.drawRoundRect(new RectF(vw - 196, 68, vw - 126, 138), 14, 14, paint);
    paint.setStyle(Paint.Style.FILL);
    text.setTextAlign(Paint.Align.CENTER); text.setTextSize(28); text.setColor(Color.WHITE);
    String itemTxt = "—";
    if (player.item == 0) itemTxt = "⚡";
    else if (player.item == 1) itemTxt = "◆";
    else if (player.item == 2) itemTxt = "●";
    else if (player.item == 3) itemTxt = "◈";
    else if (player.item == 4) itemTxt = "ϟ";
    c.drawText(itemTxt, vw - 161, 116, text);
    // speed
    int mph = (int) (Math.abs(player.speed) * 480);
    String mphS = mph + " MPH";
    paint.setColor(0xB0000000);
    c.drawRoundRect(new RectF(vw * 0.5f - 62, vh - 50, vw * 0.5f + 62, vh - 12), 10, 10, paint);
    text.setTextAlign(Paint.Align.CENTER); text.setTextSize(22); text.setColor(Color.WHITE);
    c.drawText(mphS, vw * 0.5f, vh - 23, text);
    // fps
    text.setTextAlign(Paint.Align.LEFT); text.setTextSize(14); text.setColor(0xAAFFFFFF);
    paint.setColor(0x88000000); c.drawRoundRect(new RectF(10, vh - 36, 84, vh - 8), 8, 8, paint);
    text.setTextAlign(Paint.Align.LEFT); text.setTextSize(16); text.setColor(0xEEFFFFFF);
    c.drawText(String.format("%.0f FPS", fps), 18, vh - 16, text);
    // mute
    paint.setColor(0x99000000); c.drawRoundRect(btnMute, 10, 10, paint);
    text.setTextAlign(Paint.Align.CENTER); text.setTextSize(16); text.setColor(Color.WHITE);
    c.drawText(muted ? "MUTE" : "SOUND", btnMute.centerX(), btnMute.centerY() + 6, text);
    drawMinimap(c);
  }

  void drawMinimap(Canvas c) {
    float s = 110;
    float left = vw - s - 16, top = vh - s - 110;
    paint.setColor(0xA0102840); c.drawRoundRect(new RectF(left, top, left + s, top + s), 12, 12, paint);
    paint.setStrokeWidth(5); paint.setStyle(Paint.Style.STROKE); paint.setColor(0xFFE8E8E8);
    Path p = new Path();
    for (int i = 0; i <= pathN; i++) {
      float x = left + pathX[i % pathN] * s, y = top + pathY[i % pathN] * s;
      if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
    }
    c.drawPath(p, paint); paint.setStyle(Paint.Style.FILL);
    for (int i = 0; i < 6; i++) {
      Kart k = karts[i];
      paint.setColor(i == 0 ? 0xFFFFEE55 : k.color);
      c.drawCircle(left + k.x * s, top + k.y * s, i == 0 ? 5 : 3.5f, paint);
    }
  }

  void drawTouch(Canvas c) {
    paint.setColor(0x44FFFFFF);
    c.drawRoundRect(btnL, 18, 18, paint); c.drawRoundRect(btnR, 18, 18, paint);
    c.drawRoundRect(btnBrake, 14, 14, paint);
    paint.setColor(0x554080FF); c.drawRoundRect(btnDrift, 18, 18, paint);
    paint.setColor(0x55FFC828); c.drawRoundRect(btnItem, 18, 18, paint);
    text.setTextAlign(Paint.Align.CENTER); text.setColor(Color.WHITE); text.setTextSize(28);
    drawArrow(c, btnL.centerX(), btnL.centerY(), -1, btnL.width() * 0.26f);
    drawArrow(c, btnR.centerX(), btnR.centerY(), 1, btnR.width() * 0.26f);
    text.setTextSize(14); c.drawText("BRAKE", btnBrake.centerX(), btnBrake.centerY() + 5, text);
    text.setTextSize(16); c.drawText("DRIFT", btnDrift.centerX(), btnDrift.centerY() + 6, text);
    c.drawText("ITEM", btnItem.centerX(), btnItem.centerY() + 6, text);
  }


  void drawArrow(Canvas c, float cx, float cy, int dir, float s) {
    paint.setStyle(Paint.Style.FILL); paint.setColor(Color.WHITE);
    Path p = new Path();
    p.moveTo(cx + dir * s, cy);
    p.lineTo(cx - dir * s * 0.6f, cy - s);
    p.lineTo(cx - dir * s * 0.6f, cy + s);
    p.close();
    c.drawPath(p, paint);
  }

  void drawCountdown(Canvas c) {
    text.setTextAlign(Paint.Align.CENTER); text.setColor(Color.WHITE); text.setTextSize(120);
    String s = countdown <= 0 ? "GO!" : String.valueOf(Math.max(1, countdown));
    c.drawText(s, vw * 0.5f, vh * 0.42f, text);
  }

  void drawTitle(Canvas c) {
    // fake track backdrop
    skyR = 120; skyG = 180; skyB = 230; grassR = 42; grassG = 110; grassB = 48; trackTheme = 0;
    for (int y = 0; y < vh / 2; y++) {
      float t = y / (float) (vh / 2);
      paint.setColor(Color.rgb((int) (120 * (1 - t * 0.2f)), (int) (180 * (1 - t * 0.1f)), 230));
      c.drawRect(0, y, vw, y + 1, paint);
    }
    drawSkyline(c);
    paint.setColor(0xFF3A6A38); c.drawRect(0, vh / 2, vw, vh, paint);
    paint.setColor(0xFF3A3A40); c.drawRect(0, vh * 0.62f, vw, vh * 0.85f, paint);
    paint.setColor(0xFFD03030); c.drawRect(0, vh * 0.62f, vw, vh * 0.64f, paint);
    paint.setColor(0xFFE8E8E8); c.drawRect(0, vh * 0.84f, vw, vh * 0.85f, paint);

    paint.setColor(0xEE102038); c.drawRoundRect(new RectF(vw * 0.2f, vh * 0.18f, vw * 0.8f, vh * 0.78f), 22, 22, paint);
    paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(4); paint.setColor(0xFF4EC5FF);
    c.drawRoundRect(new RectF(vw * 0.2f, vh * 0.18f, vw * 0.8f, vh * 0.78f), 22, 22, paint);
    paint.setStyle(Paint.Style.FILL);
    text.setTextAlign(Paint.Align.CENTER); text.setTextSize(56); text.setColor(0xFFFFD24A);
    c.drawText("GLENKART", vw * 0.5f, vh * 0.32f, text);
    text.setTextSize(18); text.setColor(0xCCEEF6FF);
    c.drawText("Scottish arcade kart racing", vw * 0.5f, vh * 0.40f, text);
    text.setTextSize(14); c.drawText("Offline native · Touch · Gamepad · Auto-gas on", vw * 0.5f, vh * 0.46f, text);
    paint.setColor(0xFF2A90D0); c.drawRoundRect(btnPlay, 14, 14, paint);
    text.setTextSize(26); text.setColor(Color.WHITE); c.drawText("PLAY", btnPlay.centerX(), btnPlay.centerY() + 10, text);
    paint.setColor(0x99000000); c.drawRoundRect(btnMute, 10, 10, paint);
    text.setTextSize(14); c.drawText(muted ? "MUTE" : "SOUND", btnMute.centerX(), btnMute.centerY() + 5, text);
  }

  void drawSelect(Canvas c) {
    c.drawColor(0xFF0B1A33);
    text.setTextAlign(Paint.Align.CENTER); text.setColor(0xFFFFD24A); text.setTextSize(32);
    c.drawText("PICK RACER", vw * 0.5f, 48, text);
    float cardW = Math.min(160, vw / 5f), cardH = 110;
    float startX = vw * 0.5f - (4 * cardW + 3 * 12) / 2f;
    for (int i = 0; i < 4; i++) {
      float x = startX + i * (cardW + 12);
      racerHit[i].set(x, 70, x + cardW, 70 + cardH);
      paint.setColor(selRacer == i ? 0xFF2A4060 : 0xFF102038);
      c.drawRoundRect(racerHit[i], 12, 12, paint);
      if (selRacer == i) { paint.setStyle(Paint.Style.STROKE); paint.setColor(0xFFFFD24A); paint.setStrokeWidth(3); c.drawRoundRect(racerHit[i], 12, 12, paint); paint.setStyle(Paint.Style.FILL); }
      paint.setColor(racerCols[i]); c.drawRoundRect(new RectF(x + 40, 85, x + cardW - 40, 125), 8, 8, paint);
      text.setTextSize(14); text.setColor(Color.WHITE); c.drawText(racerNames[i], racerHit[i].centerX(), 145, text);
      text.setTextSize(11); text.setColor(0xAABBCCDD);
      c.drawText("S" + (int) (racerStats[i][0] * 100) + " A" + (int) (racerStats[i][1] * 100) + " H" + (int) (racerStats[i][2] * 100), racerHit[i].centerX(), 165, text);
    }
    text.setTextSize(32); text.setColor(0xFFFFD24A); c.drawText("PICK TRACK", vw * 0.5f, 230, text);
    float tw = Math.min(220, vw / 3.5f), th = 90;
    float ts = vw * 0.5f - (3 * tw + 2 * 14) / 2f;
    for (int i = 0; i < 3; i++) {
      float x = ts + i * (tw + 14);
      trackHit[i].set(x, 250, x + tw, 250 + th);
      paint.setColor(selTrack == i ? 0xFF2A4060 : 0xFF102038);
      c.drawRoundRect(trackHit[i], 12, 12, paint);
      if (selTrack == i) { paint.setStyle(Paint.Style.STROKE); paint.setColor(0xFF4EC5FF); paint.setStrokeWidth(3); c.drawRoundRect(trackHit[i], 12, 12, paint); paint.setStyle(Paint.Style.FILL); }
      text.setTextSize(16); text.setColor(Color.WHITE); c.drawText(trackNames[i], trackHit[i].centerX(), 300, text);
    }
    paint.setColor(0xFF334455); c.drawRoundRect(btnBack, 12, 12, paint);
    paint.setColor(0xFF2A90D0); c.drawRoundRect(btnStart, 12, 12, paint);
    text.setTextSize(20); text.setColor(Color.WHITE);
    c.drawText("BACK", btnBack.centerX(), btnBack.centerY() + 7, text);
    c.drawText("START RACE", btnStart.centerX(), btnStart.centerY() + 7, text);
  }

  void drawFinish(Canvas c) {
    paint.setColor(0xAA000000); c.drawRect(0, 0, vw, vh, paint);
    paint.setColor(0xFF102038); c.drawRoundRect(new RectF(vw * 0.3f, vh * 0.25f, vw * 0.7f, vh * 0.7f), 18, 18, paint);
    paint.setStyle(Paint.Style.STROKE); paint.setColor(0xFFFFD24A); paint.setStrokeWidth(3);
    c.drawRoundRect(new RectF(vw * 0.3f, vh * 0.25f, vw * 0.7f, vh * 0.7f), 18, 18, paint);
    paint.setStyle(Paint.Style.FILL);
    text.setTextAlign(Paint.Align.CENTER); text.setTextSize(40); text.setColor(0xFFFFD24A);
    c.drawText(ORD[player.place] + "!", vw * 0.5f, vh * 0.38f, text);
    text.setTextSize(18); text.setColor(Color.WHITE);
    c.drawText(player.name + "  ·  " + trackNames[selTrack], vw * 0.5f, vh * 0.46f, text);
    btnPlay.set(vw * 0.5f - 110, vh * 0.52f, vw * 0.5f + 110, vh * 0.52f + 50);
    btnBack.set(vw * 0.5f - 110, vh * 0.60f, vw * 0.5f + 110, vh * 0.60f + 46);
    paint.setColor(0xFF2A90D0); c.drawRoundRect(btnPlay, 12, 12, paint);
    paint.setColor(0xFF334455); c.drawRoundRect(btnBack, 12, 12, paint);
    text.setTextSize(18); c.drawText("RACE AGAIN", btnPlay.centerX(), btnPlay.centerY() + 6, text);
    c.drawText("MENU", btnBack.centerX(), btnBack.centerY() + 6, text);
  }

  /* ---------------- loop ---------------- */
  @Override public void run() {
    lastFrame = SystemClock.uptimeMillis();
    // warm title colors
    skyR = 120; skyG = 180; skyB = 230; grassR = 42; grassG = 110; grassB = 48; trackTheme = 0;
    while (running) {
      long now = SystemClock.uptimeMillis();
      float dt = Math.min(0.05f, (now - lastFrame) / 1000f);
      lastFrame = now;
      update(dt);
      Canvas canvas = null;
      try {
        canvas = holder.lockCanvas();
        if (canvas != null) {
          synchronized (holder) { renderFrame(canvas); }
        }
      } finally {
        if (canvas != null) {
          try { holder.unlockCanvasAndPost(canvas); } catch (Exception ignored) {}
        }
      }
      long frameMs = SystemClock.uptimeMillis() - now;
      fpsAcc += frameMs; fpsN++;
      if (fpsN >= 30) { fps = 1000f / Math.max(1f, fpsAcc / fpsN); fpsAcc = 0; fpsN = 0; }
      long sleep = 16 - frameMs;
      if (sleep > 0) try { Thread.sleep(sleep); } catch (InterruptedException e) { break; }
    }
  }
}
