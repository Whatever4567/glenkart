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
      int idx = (pathN - 1 - i) % pathN;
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

  /* ---------------- Mode-7 render ---------------- */
  public void renderFrame(Canvas c) {
    c.drawColor(Color.rgb(skyR > 0 ? skyR : 30, skyG > 0 ? skyG : 40, skyB > 0 ? skyB : 60));
    if (screen == 0) { drawTitle(c); return; }
    if (screen == 1) { drawSelect(c); return; }
    if (mapBmp == null) return;

    // sky gradient
    for (int y = 0; y < vh / 2; y++) {
      float t = y / (float) (vh / 2);
      paint.setColor(Color.rgb(
          (int) (skyR * (1 - t * 0.25f)),
          (int) (skyG * (1 - t * 0.15f)),
          (int) (skyB)));
      c.drawRect(0, y, vw, y + 1, paint);
    }
    drawSkyline(c);

    // Mode-7 ground
    float camX = player.x, camY = player.y, camA = player.a;
    float fovPunch = player.turbo > 0 ? 1.08f : 1f;
    int horizon = vh / 2;
    float near = 0.012f, far = 0.55f * fovPunch;

    // scanline Mode-7 into a buffer strip approach
    for (int sy = horizon; sy < vh; sy++) {
      float row = (sy - horizon + 1) / (float) (vh - horizon);
      float z = near / Math.max(0.001f, row); // perspective distance
      // actually classic: distance grows as we go down
      float dist = lerp(0.02f, far, row * row);
      float sampleW = dist * 1.15f * fovPunch;
      float ca = (float) Math.cos(camA), sa = (float) Math.sin(camA);
      // left and right world points
      float lx = camX + ca * dist - sa * sampleW;
      float ly = camY + sa * dist + ca * sampleW;
      float rx = camX + ca * dist + sa * sampleW;
      float ry = camY + sa * dist - ca * sampleW;
      // sample across the scanline (step for speed)
      int step = Math.max(1, vw / 320);
      for (int sx = 0; sx < vw; sx += step) {
        float u = sx / (float) (vw - 1);
        float wx = lx + (rx - lx) * u;
        float wy = ly + (ry - ly) * u;
        // wrap
        wx = wx - (float) Math.floor(wx);
        wy = wy - (float) Math.floor(wy);
        int mx = Math.min(MAP - 1, Math.max(0, (int) (wx * MAP)));
        int my = Math.min(MAP - 1, Math.max(0, (int) (wy * MAP)));
        int col = mapPix[my * MAP + mx];
        paint.setColor(col);
        c.drawRect(sx, sy, sx + step, sy + 1, paint);
      }
    }

    // depth-sorted karts + boxes as billboards
    ArrayList<float[]> sprites = new ArrayList<>();
    for (int i = 0; i < 6; i++) {
      Kart k = karts[i];
      float[] p = project(k.x, k.y, camX, camY, camA, horizon, far, fovPunch);
      if (p != null) sprites.add(new float[]{p[0], p[1], p[2], i, 0}); // 0=kart
    }
    for (int b = 0; b < boxN; b++) if (boxAlive[b]) {
      float[] p = project(boxX[b], boxY[b], camX, camY, camA, horizon, far, fovPunch);
      if (p != null) sprites.add(new float[]{p[0], p[1], p[2], b, 1});
    }
    for (float[] h : thistles) {
      float[] p = project(h[0], h[1], camX, camY, camA, horizon, far, fovPunch);
      if (p != null) sprites.add(new float[]{p[0], p[1], p[2], -1, 2});
    }
    for (float[] s : stones) {
      float[] p = project(s[0], s[1], camX, camY, camA, horizon, far, fovPunch);
      if (p != null) sprites.add(new float[]{p[0], p[1], p[2], -2, 3});
    }
    sprites.sort((a, b2) -> Float.compare(b2[2], a[2])); // far to near? near last = draw last
    // draw far first (larger z dist first)
    for (int i = sprites.size() - 1; i >= 0; i--) {
      float[] s = sprites.get(i);
      if (s[4] == 0) drawKartBillboard(c, karts[(int) s[3]], s[0], s[1], s[2]);
      else if (s[4] == 1) drawBox(c, s[0], s[1], s[2]);
      else if (s[4] == 2) drawThistle(c, s[0], s[1], s[2]);
      else drawStone(c, s[0], s[1], s[2]);
    }

    if (screen == 2) drawCountdown(c);
    if (screen == 3 || screen == 2) { drawHud(c); drawTouch(c); }
    if (screen == 4) drawFinish(c);
  }

  float lerp(float a, float b, float t) { return a + (b - a) * t; }

  float[] project(float x, float y, float cx, float cy, float ca, int horizon, float far, float fov) {
    float dx = x - cx, dy = y - cy;
    // wrap shortest
    if (dx > 0.5f) dx -= 1f; if (dx < -0.5f) dx += 1f;
    if (dy > 0.5f) dy -= 1f; if (dy < -0.5f) dy += 1f;
    float cos = (float) Math.cos(ca), sin = (float) Math.sin(ca);
    float fwd = dx * cos + dy * sin;
    float side = -dx * sin + dy * cos;
    if (fwd < 0.02f || fwd > far * 1.2f) return null;
    float scale = (0.18f / fwd) * fov;
    float sx = vw * 0.5f + side * scale * vw * 1.4f;
    float sy = horizon + (fwd / far) * (vh - horizon) * 0.92f;
    // better: perspective
    sy = horizon + (0.02f / fwd) * (vh * 0.55f);
    if (sy < horizon - 5 || sy > vh + 40) return null;
    return new float[]{sx, sy, fwd};
  }

  void drawSkyline(Canvas c) {
    paint.setStyle(Paint.Style.FILL);
    int base = vh / 2;
    if (trackTheme == 0) { // Dalmuir towers
      int[] xs = {vw/8, vw/5, vw*3/10, vw/2, vw*2/3, vw*4/5};
      for (int i = 0; i < xs.length; i++) {
        int h = 70 + (i * 17) % 40;
        paint.setColor(0xFF6A7A8A); c.drawRect(xs[i], base - h, xs[i] + 34, base, paint);
        paint.setColor(0xFF8A5A40); c.drawRect(xs[i], base - 14, xs[i] + 34, base, paint); // brick base
        paint.setColor(0xFFCFE8FF);
        for (int row = 0; row < 6; row++) for (int col = 0; col < 3; col++) {
          c.drawRect(xs[i] + 6 + col * 9, base - h + 8 + row * 10, xs[i] + 12 + col * 9, base - h + 14 + row * 10, paint);
        }
      }
    } else if (trackTheme == 1) { // mountains + pines
      paint.setColor(0xFF3A5548);
      Path m = new Path(); m.moveTo(0, base); m.lineTo(vw*0.2f, base-90); m.lineTo(vw*0.4f, base); m.close(); c.drawPath(m, paint);
      m = new Path(); m.moveTo(vw*0.3f, base); m.lineTo(vw*0.55f, base-120); m.lineTo(vw*0.8f, base); m.close(); c.drawPath(m, paint);
      paint.setColor(0xFF1A4A28);
      for (int i = 0; i < 18; i++) {
        float x = i * vw / 18f + 10;
        Path t = new Path(); t.moveTo(x, base - 28); t.lineTo(x - 8, base); t.lineTo(x + 8, base); t.close(); c.drawPath(t, paint);
      }
      // loch shimmer band
      paint.setColor(0x6630A0D0); c.drawRect(0, base - 6, vw, base, paint);
    } else { // shipyard cranes
      paint.setColor(0xFF4A5560); c.drawRect(0, base - 20, vw, base, paint);
      paint.setStrokeWidth(4); paint.setColor(0xFFC8A050); paint.setStyle(Paint.Style.STROKE);
      for (int i = 0; i < 4; i++) {
        float x = vw * (0.15f + i * 0.22f);
        c.drawLine(x, base, x, base - 100, paint);
        c.drawLine(x, base - 95, x + 60, base - 70, paint);
      }
      paint.setStyle(Paint.Style.FILL);
    }
    // clouds
    paint.setColor(0x55FFFFFF);
    for (int i = 0; i < 5; i++) {
      float x = ((SystemClock.uptimeMillis() / 40 + i * 200) % (vw + 120)) - 60;
      c.drawCircle(x, 40 + i * 13, 22, paint);
      c.drawCircle(x + 20, 44 + i * 13, 16, paint);
    }
  }

  void drawKartBillboard(Canvas c, Kart k, float sx, float sy, float dist) {
    float sc = clamp(140f / Math.max(0.04f, dist), 8f, 70f);
    // shadow
    paint.setColor(0x66000000);
    c.drawOval(sx - sc * 0.55f, sy - sc * 0.12f, sx + sc * 0.55f, sy + sc * 0.12f, paint);
    // body
    paint.setColor(k.color);
    c.drawRoundRect(new RectF(sx - sc * 0.45f, sy - sc * 0.55f, sx + sc * 0.45f, sy - sc * 0.05f), 6, 6, paint);
    paint.setColor(k.accent);
    c.drawRect(sx - sc * 0.25f, sy - sc * 0.5f, sx + sc * 0.25f, sy - sc * 0.28f, paint); // windscreen/shade
    // wheels
    paint.setColor(0xFF111111);
    c.drawCircle(sx - sc * 0.4f, sy - sc * 0.1f, sc * 0.14f, paint);
    c.drawCircle(sx + sc * 0.4f, sy - sc * 0.1f, sc * 0.14f, paint);
    // drift sparks
    if (k.spark == 1) { paint.setColor(0xFF4AA0FF); c.drawCircle(sx - sc * 0.5f, sy, sc * 0.1f, paint); c.drawCircle(sx + sc * 0.5f, sy, sc * 0.1f, paint); }
    if (k.spark == 2) { paint.setColor(0xFFFF8A28); c.drawCircle(sx - sc * 0.55f, sy, sc * 0.12f, paint); c.drawCircle(sx + sc * 0.55f, sy, sc * 0.12f, paint); }
    if (k.shield > 0) { paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(3); paint.setColor(0xFFAA66FF); c.drawCircle(sx, sy - sc * 0.3f, sc * 0.6f, paint); paint.setStyle(Paint.Style.FILL); }
  }

  void drawBox(Canvas c, float sx, float sy, float dist) {
    float sc = clamp(90f / Math.max(0.04f, dist), 6f, 40f);
    float spin = (SystemClock.uptimeMillis() / 200f);
    paint.setColor(0xFFFFD24A);
    c.save(); c.translate(sx, sy - sc); c.rotate((float) Math.toDegrees(spin));
    c.drawRoundRect(new RectF(-sc * 0.4f, -sc * 0.4f, sc * 0.4f, sc * 0.4f), 4, 4, paint);
    text.setTextSize(sc * 0.7f); text.setColor(0xFF222222); text.setTextAlign(Paint.Align.CENTER);
    c.drawText("?", 0, sc * 0.22f, text);
    c.restore();
  }
  void drawThistle(Canvas c, float sx, float sy, float dist) {
    float sc = clamp(80f / Math.max(0.04f, dist), 5f, 30f);
    paint.setColor(0xFF8A30C0);
    Path p = new Path(); p.moveTo(sx, sy - sc); p.lineTo(sx - sc * 0.4f, sy); p.lineTo(sx + sc * 0.4f, sy); p.close();
    c.drawPath(p, paint);
  }
  void drawStone(Canvas c, float sx, float sy, float dist) {
    float sc = clamp(80f / Math.max(0.04f, dist), 5f, 28f);
    paint.setColor(0xFF8A8A90); c.drawOval(sx - sc * 0.5f, sy - sc * 0.3f, sx + sc * 0.5f, sy + sc * 0.15f, paint);
  }

  /* ---------------- HUD / menus ---------------- */
  void drawHud(Canvas c) {
    text.setTextAlign(Paint.Align.LEFT);
    // position
    paint.setColor(0x99000000); c.drawRoundRect(new RectF(12, 12, 120, 64), 12, 12, paint);
    text.setColor(Color.WHITE); text.setTextSize(34);
    c.drawText(ORD[player.place], 24, 50, text);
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
    c.drawRoundRect(new RectF(vw - 90, 70, vw - 20, 140), 14, 14, paint);
    paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(3); paint.setColor(0xFFFFD24A);
    c.drawRoundRect(new RectF(vw - 90, 70, vw - 20, 140), 14, 14, paint);
    paint.setStyle(Paint.Style.FILL);
    text.setTextAlign(Paint.Align.CENTER); text.setTextSize(28); text.setColor(Color.WHITE);
    String itemTxt = "—";
    if (player.item == 0) itemTxt = "⚡";
    else if (player.item == 1) itemTxt = "◆";
    else if (player.item == 2) itemTxt = "●";
    else if (player.item == 3) itemTxt = "◈";
    else if (player.item == 4) itemTxt = "ϟ";
    c.drawText(itemTxt, vw - 55, 118, text);
    // speed
    text.setTextSize(18); text.setColor(0xDDFFFFFF);
    int mph = (int) (Math.abs(player.speed) * 480);
    c.drawText(mph + " MPH", vw * 0.5f, vh - 100, text);
    // fps
    text.setTextAlign(Paint.Align.LEFT); text.setTextSize(14); text.setColor(0xAAFFFFFF);
    c.drawText(String.format("%.0f", fps), 18, vh - 18, text);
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
    paint.setStrokeWidth(2); paint.setStyle(Paint.Style.STROKE); paint.setColor(0xFF888888);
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
    c.drawText("<", btnL.centerX(), btnL.centerY() + 10, text);
    c.drawText(">", btnR.centerX(), btnR.centerY() + 10, text);
    text.setTextSize(14); c.drawText("BRAKE", btnBrake.centerX(), btnBrake.centerY() + 5, text);
    text.setTextSize(16); c.drawText("DRIFT", btnDrift.centerX(), btnDrift.centerY() + 6, text);
    c.drawText("ITEM", btnItem.centerX(), btnItem.centerY() + 6, text);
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
