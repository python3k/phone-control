package local.pcphone;

// Turns a box in one picture into a sighting kept in the session store, and a sighting back into a box in the picture
// the camera shows now. P1 is StationaryPlacement (3DoF, orientation only); a GPS-based placement for a moving phone
// and later an ARCore one can replace it behind this interface.
interface ObjectPlacement {

    Sighting sight(VisionBox box, CapturePose pose);

    // null when the object is not in view (behind the camera or its centre outside the picture)
    VisionBox place(Sighting sighting, CapturePose view);

    String name();
}
