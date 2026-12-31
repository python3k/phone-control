package local.pcphone;

// Something that poses a rigged figure (GlbRig) over time: a glTF animation (GlbClip), the built-in test motion
// (NpcTestMotion) or the rest pose. pose() receives the rest pose in out and changes the nodes it moves; time runs from 0
// to duration() (0 for a still pose). NpcPlayer plays them, loops them and fades between two.
interface NpcMotion {

    String name();

    double duration();

    void pose(double seconds, NpcPose out);

    // The rest pose as it is: every node at its file transform.
    NpcMotion REST = new NpcMotion() {
        @Override
        public String name() {
            return "rest";
        }

        @Override
        public double duration() {
            return 0;
        }

        @Override
        public void pose(double seconds, NpcPose out) {
        }
    };
}
