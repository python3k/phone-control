package local.pcphone;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class CameraLensCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        expect("wide by name", CameraLens.WIDE, CameraLens.named("wide"));
        expect("ultra-wide with a hyphen", CameraLens.ULTRA_WIDE, CameraLens.named("Ultra-wide"));
        expect("ultrawide in one word", CameraLens.ULTRA_WIDE, CameraLens.named("ultrawide"));
        expect("tele", CameraLens.TELE, CameraLens.named("tele"));
        expect("an unknown name names no lens", true, CameraLens.named("front") == null);
        expect("ultra-wide reads back as ultrawide", "ultrawide", CameraLens.ULTRA_WIDE.plainName());
        List<CameraLens.BackCamera> s21 = Arrays.asList(new CameraLens.BackCamera("0", 5.4f), new CameraLens.BackCamera("2", 2.2f));
        expect("wide is the first back camera", "0", CameraLens.WIDE.cameraId(s21));
        expect("ultra-wide is the shortest focal length", "2", CameraLens.ULTRA_WIDE.cameraId(s21));
        expect("tele uses the main camera", "0", CameraLens.TELE.cameraId(s21));
        expect("tele zooms", 3.0f, CameraLens.TELE.zoom());
        expect("wide does not zoom", 1.0f, CameraLens.WIDE.zoom());
        expect("wide then ultra-wide", CameraLens.ULTRA_WIDE, CameraLens.WIDE.next(s21, 10f));
        expect("ultra-wide then tele", CameraLens.TELE, CameraLens.ULTRA_WIDE.next(s21, 10f));
        expect("tele wraps to wide", CameraLens.WIDE, CameraLens.TELE.next(s21, 10f));
        expect("no zoom: tele is skipped", CameraLens.WIDE, CameraLens.ULTRA_WIDE.next(s21, 2f));
        List<CameraLens.BackCamera> one = Collections.singletonList(new CameraLens.BackCamera("0", 4f));
        expect("one camera: ultra-wide is skipped", CameraLens.TELE, CameraLens.WIDE.next(one, 8f));
        expect("one camera, no zoom: stays wide", CameraLens.WIDE, CameraLens.WIDE.next(one, 1f));
        expect("no back camera: wide", CameraLens.WIDE, CameraLens.WIDE.next(Collections.emptyList(), 1f));
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void expect(String what, Object wanted, Object got) {
        checks++;
        if (!wanted.equals(got)) {
            failures++;
            System.out.println("FAILED " + what + ": wanted " + wanted + ", got " + got);
        }
    }
}
