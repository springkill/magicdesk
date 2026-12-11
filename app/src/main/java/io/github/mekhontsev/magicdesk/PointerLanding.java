package io.github.mekhontsev.magicdesk;

/**
 * Places the shared cursor at a crossing's arrival point using only relative motion.
 * Android exposes no cursor position API to the shell; the arrival edge's strip reports
 * hover positions, which close the loop against Android's pointer acceleration.
 *
 * <p>The first move pushes the cursor against the arrival edge, where it clamps exactly.
 * Each strip report then corrects the coordinate along that edge, refining the gain from the
 * previous step. The final move steps inward so the arrival strip releases the pointer. The
 * cursor stays hidden throughout, so every step is visible as a pause: the gain one landing
 * learns seeds the next, and an error below one percent of the edge is accepted.
 */
final class PointerLanding {
    static final float SLAM = 100_000f;
    static final int INSET = 6;
    static final int MAX_STEPS = 4;
    // Android applies a new association asynchronously; an early push can still land on the
    // previous display, so an unanswered push is repeated before giving up.
    static final int MAX_PUSHES = 3;
    // Corrections follow the previous move within a frame, a speed Android fully accelerates;
    // bound a single move so a wrong estimate cannot throw the cursor across the display.
    static final float MAX_CORRECTION = 1_000f;
    // Measured on that fully accelerated path: about two pixels per relative unit.
    static final float INITIAL_GAIN = 2f;
    static final float MIN_GAIN = 0.5f;
    static final float MAX_GAIN = 5f;
    // A correction expected to move fewer pixels is dominated by the user's own motion.
    static final float MIN_GAIN_SAMPLE = 40f;
    // System bars can cover the ends of an edge; land slightly inside so the strip keeps
    // reporting the pointer.
    static final int MAX_EDGE_MARGIN = 120;

    record Move(float dx, float dy, boolean done) { }

    private final DisplayArrangement.Edge mEdge;
    private final int mTarget;
    private final int mTolerance;
    private int mSteps;
    private float mGain;
    private float mLastRequest;
    private Integer mLastAlong;
    private boolean mDone;
    private boolean mReported;
    private boolean mConverged;
    private int mPushes;

    PointerLanding(final DisplayArrangement.Edge arrivalEdge, final int targetAlong, final int edgeLength) {
        this(arrivalEdge, targetAlong, edgeLength, INITIAL_GAIN);
    }

    PointerLanding(final DisplayArrangement.Edge arrivalEdge, final int targetAlong, final int edgeLength,
            final float gain) {
        mEdge = arrivalEdge;
        final int margin = Math.min(MAX_EDGE_MARGIN, edgeLength / 20);
        mTarget = Math.max(margin, Math.min(edgeLength - 1 - margin, targetAlong));
        // One percent of an edge is not a visible misplacement, but every extra step is.
        mTolerance = tolerance(edgeLength);
        mGain = clampGain(gain);
    }

    static int tolerance(final int edgeLength) { return Math.max(8, edgeLength / 100); }

    int target() { return mTarget; }
    int tolerance() { return mTolerance; }
    float gain() { return mGain; }

    DisplayArrangement.Edge edge() { return mEdge; }
    boolean done() { return mDone; }
    boolean reported() { return mReported; }
    /** Reached the target: only then does its gain describe Android's acceleration. */
    boolean converged() { return mConverged; }

    Move start() {
        mPushes++;
        return switch (mEdge) {
            case LEFT -> new Move(-SLAM, 0, false);
            case RIGHT -> new Move(SLAM, 0, false);
            case TOP -> new Move(0, -SLAM, false);
            case BOTTOM -> new Move(0, SLAM, false);
        };
    }

    /** A hover report from the arrival strip at {@code along}. */
    Move onPosition(final int along) {
        if (mDone) return null;
        mReported = true;
        if (mLastAlong != null && Math.abs(mLastRequest) * mGain >= MIN_GAIN_SAMPLE) {
            final float observed = along - mLastAlong;
            final float gain = observed / mLastRequest;
            // An impossible gain measured the user's motion, not the correction.
            if (gain >= MIN_GAIN && gain <= MAX_GAIN) mGain = gain;
        }
        final int error = mTarget - along;
        if (Math.abs(error) <= mTolerance) {
            mConverged = true;
            return finish();
        }
        if (mSteps >= MAX_STEPS) return finish();
        mSteps++;
        mLastAlong = along;
        mLastRequest = request(error);
        return alongMove(mLastRequest);
    }

    /** No report arrived in time: stop correcting where the pointer is. */
    Move onTimeout() {
        if (mDone) return null;
        if (!mReported && mPushes < MAX_PUSHES) return start();
        return finish();
    }

    private float request(final int error) {
        return Math.max(-MAX_CORRECTION, Math.min(MAX_CORRECTION, error / mGain));
    }

    private static float clampGain(final float gain) {
        return Math.max(MIN_GAIN, Math.min(MAX_GAIN, gain));
    }

    private Move finish() {
        mDone = true;
        return switch (mEdge) {
            case LEFT -> new Move(INSET, 0, true);
            case RIGHT -> new Move(-INSET, 0, true);
            case TOP -> new Move(0, INSET, true);
            case BOTTOM -> new Move(0, -INSET, true);
        };
    }

    private Move alongMove(final float amount) {
        return mEdge == DisplayArrangement.Edge.LEFT || mEdge == DisplayArrangement.Edge.RIGHT
                ? new Move(0, amount, false) : new Move(amount, 0, false);
    }
}
