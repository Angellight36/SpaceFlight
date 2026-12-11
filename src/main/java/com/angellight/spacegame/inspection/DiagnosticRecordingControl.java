package com.angellight.spacegame.inspection;

/** Narrow client boundary used by the inspection UI to control authoritative diagnostic capture. */
public interface DiagnosticRecordingControl {
    /** Requests a recording for the observed body or the local player's current and future spacecraft. */
    void startRecording(long observedBodyId, boolean followControlledSpacecraft, int categoryMask);

    /** Requests that the active recording be flushed and stopped. */
    void stopRecording();

    /** {@return whether the server has acknowledged an active recording} */
    boolean isRecording();

    /** {@return whether a start or stop request is awaiting a server response} */
    boolean isRecordingRequestPending();

    /** {@return the latest concise server response and output path} */
    String recordingStatus();
}
