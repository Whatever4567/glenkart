package com.glencraft.glenkart;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;

/** Tiny synth SFX/music via AudioTrack — zero audio files. */
public class AudioEngine {
  private AudioTrack track;
  private Thread thread;
  private volatile boolean running;
  private volatile boolean muted;
  private volatile float engineHz = 80f;
  private volatile float engineGain = 0f;
  private volatile int beepFreq;
  private volatile int beepLeft;
  private volatile float beepGain;
  private final int sampleRate = 22050;

  public synchronized void start() {
    if (running) return;
    int min = AudioTrack.getMinBufferSize(sampleRate,
        AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
    int buf = Math.max(min, sampleRate / 10);
    track = new AudioTrack(AudioManager.STREAM_MUSIC, sampleRate,
        AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
        buf, AudioTrack.MODE_STREAM);
    running = true;
    track.play();
    thread = new Thread(this::loop, "gk-audio");
    thread.setPriority(Thread.NORM_PRIORITY - 1);
    thread.start();
  }

  public synchronized void stop() {
    running = false;
    if (thread != null) {
      try { thread.join(200); } catch (InterruptedException ignored) {}
      thread = null;
    }
    if (track != null) {
      try { track.stop(); } catch (Exception ignored) {}
      track.release();
      track = null;
    }
  }

  public void setMuted(boolean m) { muted = m; if (m) engineGain = 0f; }
  public boolean isMuted() { return muted; }

  public void setEngine(float speed01) {
    engineHz = 70f + speed01 * 140f;
    engineGain = muted ? 0f : (0.02f + speed01 * 0.04f);
  }

  public void beep(int freq, int ms, float gain) {
    if (muted) return;
    beepFreq = freq;
    beepLeft = sampleRate * ms / 1000;
    beepGain = gain;
  }

  public void sfx(String kind) {
    if (muted) return;
    if ("countdown".equals(kind)) beep(440, 120, 0.18f);
    else if ("go".equals(kind)) beep(880, 220, 0.22f);
    else if ("boost".equals(kind)) beep(360, 140, 0.16f);
    else if ("item".equals(kind)) beep(660, 100, 0.16f);
    else if ("drift".equals(kind)) beep(180, 60, 0.08f);
    else if ("lap".equals(kind)) beep(740, 180, 0.18f);
    else if ("hit".equals(kind)) beep(90, 200, 0.2f);
  }

  private void loop() {
    short[] buf = new short[1024];
    double phase = 0, bphase = 0;
    while (running) {
      for (int i = 0; i < buf.length; i++) {
        double s = 0;
        if (engineGain > 0.001f) {
          phase += engineHz / sampleRate;
          if (phase > 1) phase -= 1;
          // cheap saw
          s += (phase * 2 - 1) * engineGain;
        }
        if (beepLeft > 0) {
          bphase += (double) beepFreq / sampleRate;
          if (bphase > 1) bphase -= 1;
          s += (bphase < 0.5 ? 1 : -1) * beepGain;
          beepLeft--;
        }
        if (s > 1) s = 1; else if (s < -1) s = -1;
        buf[i] = (short) (s * 24000);
      }
      AudioTrack t = track;
      if (t != null) {
        try { t.write(buf, 0, buf.length); } catch (Exception e) { break; }
      }
    }
  }
}
