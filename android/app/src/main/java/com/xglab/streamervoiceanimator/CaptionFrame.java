package com.xglab.streamervoiceanimator;

final class CaptionFrame {
    final String text;
    final boolean voiceActive;
    final boolean recognizing;
    final String status;
    final int modelProgress;

    CaptionFrame(String text, boolean voiceActive, boolean recognizing,
                 String status, int modelProgress) {
        this.text = text;
        this.voiceActive = voiceActive;
        this.recognizing = recognizing;
        this.status = status;
        this.modelProgress = modelProgress;
    }
}
