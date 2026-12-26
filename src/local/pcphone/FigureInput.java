package local.pcphone;

import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.List;

// What a FigureBuilder builds a 3D figure from: either several pictures, each with its angle, or one 3D file (OBJ or
// PLY), opened only when the builder reads it.
final class FigureInput {

    interface FileSource {
        InputStream open() throws IOException;
    }

    static final String PICTURES = "pictures";
    static final String FILE = "file";

    final List<AngledPicture> pictures;
    final String fileName;
    final long fileBytes;
    final FileSource file;

    private FigureInput(List<AngledPicture> pictures, String fileName, long fileBytes, FileSource file) {
        this.pictures = pictures;
        this.fileName = fileName;
        this.fileBytes = fileBytes;
        this.file = file;
    }

    static FigureInput pictures(List<AngledPicture> pictures) {
        return new FigureInput(Collections.unmodifiableList(pictures), null, -1, null);
    }

    // bytes: the file's size, -1 when unknown.
    static FigureInput file(String name, long bytes, FileSource source) {
        return new FigureInput(Collections.<AngledPicture>emptyList(), name, bytes, source);
    }

    boolean isFile() {
        return file != null;
    }

    // Status: pictures or file.
    String kind() {
        return isFile() ? FILE : PICTURES;
    }
}
