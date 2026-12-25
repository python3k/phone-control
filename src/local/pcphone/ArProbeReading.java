package local.pcphone;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Locale;

final class ArProbeReading {

    static final long NOT_YET = -1;

    final boolean running;
    final String tracking;
    final String failure;
    final float[] position;
    final float yawDegrees;
    final float pitchDegrees;
    final float fps;
    final long firstTrackingMs;
    final String depthMode;
    final String depthState;
    final int centreDepthMm;
    final float nativeHeapMb;
    final long elapsedMs;
    final String error;
    final String ended;

    ArProbeReading(boolean running, String tracking, String failure, float[] position, float yawDegrees, float pitchDegrees,
                   float fps, long firstTrackingMs, String depthMode, String depthState, int centreDepthMm, float nativeHeapMb,
                   long elapsedMs, String error, String ended) {
        this.running = running;
        this.tracking = tracking;
        this.failure = failure;
        this.position = position;
        this.yawDegrees = yawDegrees;
        this.pitchDegrees = pitchDegrees;
        this.fps = fps;
        this.firstTrackingMs = firstTrackingMs;
        this.depthMode = depthMode;
        this.depthState = depthState;
        this.centreDepthMm = centreDepthMm;
        this.nativeHeapMb = nativeHeapMb;
        this.elapsedMs = elapsedMs;
        this.error = error;
        this.ended = ended;
    }

    static ArProbeReading never() {
        return new ArProbeReading(false, "", "", null, 0, 0, 0, NOT_YET, "", "", 0, 0, 0, "", "");
    }

    static ArProbeReading starting() {
        return new ArProbeReading(true, "STARTING", "", null, 0, 0, 0, NOT_YET, "", "", 0, 0, 0, "", "");
    }

    ArProbeReading failed(String why) {
        return new ArProbeReading(running, tracking, failure, position, yawDegrees, pitchDegrees, fps, firstTrackingMs, depthMode,
            depthState, centreDepthMm, nativeHeapMb, elapsedMs, why, ended);
    }

    ArProbeReading endedBecause(String why) {
        return new ArProbeReading(false, tracking, failure, position, yawDegrees, pitchDegrees, fps, firstTrackingMs, depthMode,
            depthState, centreDepthMm, nativeHeapMb, elapsedMs, error, why);
    }

    String logLine() {
        String pose = position == null ? "pos=none"
            : String.format(Locale.ROOT, "pos=%.3f,%.3f,%.3f yaw=%.1f pitch=%.1f", position[0], position[1], position[2], yawDegrees, pitchDegrees);
        String depth = depthState.equals("yes") ? "depth=yes centre_mm=" + centreDepthMm : "depth=" + depthState.replace(' ', '_');
        return String.format(Locale.ROOT, "arprobe t=%ds state=%s reason=%s %s fps=%.1f first_tracking_ms=%s %s native_heap_mb=%.1f",
            elapsedMs / 1000, tracking, failure, pose, fps, firstTrackingMs == NOT_YET ? "none" : String.valueOf(firstTrackingMs), depth, nativeHeapMb);
    }

    JSONObject json() throws JSONException {
        JSONObject json = new JSONObject()
            .put("event", "arprobe")
            .put("ok", error.isEmpty())
            .put("running", running)
            .put("session", ArProbe.SESSION_KIND)
            .put("tracking", tracking)
            .put("failure", failure)
            .put("fps", round(fps, 10))
            .put("first_tracking_ms", firstTrackingMs == NOT_YET ? JSONObject.NULL : firstTrackingMs)
            .put("native_heap_mb", round(nativeHeapMb, 10))
            .put("elapsed_ms", elapsedMs)
            .put("error", error)
            .put("ended", ended);
        json.put("pose", position == null ? JSONObject.NULL : new JSONObject()
            .put("x", round(position[0], 1000)).put("y", round(position[1], 1000)).put("z", round(position[2], 1000))
            .put("yaw", round(yawDegrees, 10)).put("pitch", round(pitchDegrees, 10)));
        JSONObject depth = new JSONObject().put("mode", depthMode).put("state", depthState);
        depth.put("centre_mm", depthState.equals("yes") ? centreDepthMm : JSONObject.NULL);
        json.put("depth", depth);
        return json;
    }

    private static double round(float value, int scale) {
        return Math.round(value * scale) / (double) scale;
    }
}
