package local.pcphone;

import java.util.List;

// Turns several pictures of the same person or object into one 3D figure, built once and then placed as 3D. This is
// the plug-in point for a multi-view 3D model: an implementation gets every picture with its azimuth and elevation
// and returns a figure whose views (any number, at any angles) the AR drawing blends by the camera's direction.
// FigureBuilders picks the implementation (pcphone config figure-builder). Runs on NpcStage's worker thread.
interface FigureBuilder {

    interface Progress {
        // done of total steps, for the progress line.
        void at(int done, int total);

        // True once the user dropped the build (eraser, X, a new picture): stop and throw.
        boolean cancelled();
    }

    NpcFigure build(long id, List<AngledPicture> pictures, Progress progress) throws Exception;
}
