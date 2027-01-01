package local.pcphone;

// The generic humanoid's joint ranges per role, in anatomical degrees from the anatomical zero ({min, max}: max the
// motion named, min its opposite as a negative), and the joint type each role is given (NpcGenericProfile builds the
// rows): sources the human-anatomy skill's table 6.1 (AAOS and the CDC's women 20-44) and section 5 (neck), rounded as
// the skeleton test chose for Riley. One job: the numbers, one source of truth for every rig without its own table.
// Plain Java.
final class NpcJointRanges {

    private NpcJointRanges() {
    }

    // Shoulder girdle (clavicle): ball without twist (cone).
    static final double[] GIRDLE_ELEVATION = {-10, 30};
    static final double[] GIRDLE_PROTRACTION = {-20, 20};
    // Shoulder: ball (cone + twist, the twist spread over the upper arm's twist bones); + internal rotation.
    static final double[] SHOULDER_FLEXION = {-60, 172};
    static final double[] SHOULDER_ABDUCTION = {-40, 180};
    static final double[] SHOULDER_ROTATION = {-90, 70};
    // Elbow: hinge; forearm: twist only, spread over forearm, its twist bones and hand (+ pronation).
    static final double[] ELBOW_FLEXION = {-5, 150};
    static final double[] FOREARM_PRONATION = {-90, 82};
    // Wrist: cone (its twist is the forearm's).
    static final double[] WRIST_FLEXION = {-70, 80};
    static final double[] WRIST_RADIAL = {-30, 20};
    // Fingers 2-5 by phalanx (MCP, PIP, DIP): hinges, the MCP a cone with the spread.
    static final double[][] FINGER_FLEXION = {{-20, 90}, {0, 100}, {0, 80}};
    static final double[] FINGER_SPREAD = {-15, 20};
    // Thumb (CMC, MCP, IP): the CMC a cone of flexion across the palm and abduction out of it, then hinges.
    static final double[][] THUMB_FLEXION = {{-10, 30}, {0, 55}, {-10, 80}};
    static final double[] THUMB_ABDUCTION = {-10, 45};
    // Hip: ball (cone + twist spread over the thigh's twist bones); + internal rotation.
    // Passive ends (user, 2027-01-01): a tucked squat, the thigh pressed to the belly and the calf to the thigh.
    static final double[] HIP_FLEXION = {-20, 145};
    // Out to the side: 45 for a straight leg in daily life; 85 (a dancer's range) so the legs also go wide with the knees
    // up, as when sitting cross-legged: the thigh level and 45 degrees out already takes about 64 here (user, 2027-01-01).
    static final double[] HIP_ABDUCTION = {-30, 85};
    static final double[] HIP_ROTATION = {-45, 45};
    // Knee: hinge.
    static final double[] KNEE_FLEXION = {-2, 160};
    // Ankle: ball (cone of dorsi/plantar flexion and inversion/eversion, twist about the shin: + toes out).
    static final double[] ANKLE_DORSIFLEXION = {-62, 20};
    static final double[] ANKLE_INVERSION = {-15, 35};
    static final double[] ANKLE_ABDUCTION = {-20, 10};
    // Toes as one group at the ball of the foot: hinge, + up (extension) (user, 2026-12-31: about 30 down, 60-70 up).
    static final double[] TOES_EXTENSION = {-30, 65};
    // Spine as a whole (spread evenly over its bones): flexion, side bend, rotation.
    static final double[] SPINE_FLEXION = {-40, 70};
    static final double[] SPINE_LATERAL = {-36, 36};
    static final double[] SPINE_ROTATION = {-40, 40};
    // Neck and head together (spread evenly).
    static final double[] NECK_FLEXION = {-45, 45};
    static final double[] NECK_LATERAL = {-45, 45};
    static final double[] NECK_ROTATION = {-73, 73};
    // Jaw.
    static final double[] JAW_OPEN = {0, 28};
    static final double[] JAW_LATERAL = {-7, 7};

    // The arm raise shared with the shoulder girdle (about 2:1 scapulohumeral rhythm): the upper arm's share, the girdle's
    // first bone (the clavicle) and the rest of the girdle together.
    static final double RAISE_UPPER_ARM = 0.67;
    static final double RAISE_CLAVICLE = 0.2;
    static final double RAISE_GIRDLE_REST = 0.13;
    // Pronation spread: forearm, its twist bones together, hand (all on the hand collapses the wrist: candy wrapper).
    static final double TWIST_FOREARM = 0.3;
    static final double TWIST_FOREARM_HELPERS = 0.4;
    static final double TWIST_HAND = 0.3;
    // The hamstrings: hip flexion allowed = min(HAMSTRING_CAP, HAMSTRING_BASE + HAMSTRING_PER_KNEE * knee flexion).
    static final double HAMSTRING_BASE = 80;
    static final double HAMSTRING_PER_KNEE = 0.4;
    static final double HAMSTRING_CAP = 145;
}
