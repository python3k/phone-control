package local.pcphone;

import java.io.IOException;

// A 3D file that cannot become a figure: too big, broken, empty or of a kind not supported yet. The message is shown
// to the user as it is.
final class MeshFileException extends IOException {

    MeshFileException(String message) {
        super(message);
    }
}
