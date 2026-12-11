package com.angellight.spacegame.client.inspection;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import com.angellight.spacegame.network.DiagnosticCapturePacket;

/** Narrow client boundary used by the inspection UI to control authoritative diagnostic capture. */
public interface DiagnosticRecordingControl {
    /** Requests a recording for the observed entity or the local player's current and future spacecraft. */
    void startRecording(long observedEntityId, boolean followControlledSpacecraft, int categoryMask);

    /** Requests that the active recording be flushed and stopped. */
    void stopRecording();

    /** {@return whether the server has acknowledged an active recording} */
    boolean isRecording();

    /** {@return whether a start or stop request is awaiting a server response} */
    boolean isRecordingRequestPending();

    /**
     * The active status acknowledges the exact start request that the server used to open the recorder.
     *
     * @return the sent start request while awaiting acknowledgment or recording, or {@code null} otherwise
     */
    DiagnosticCapturePacket recordingRequest();

    /** {@return the latest concise server response and output path} */
    String recordingStatus();

    /** {@return a concise description of the controlled spacecraft in the latest authoritative snapshot} */
    String controlledSpacecraftDescription();
}
