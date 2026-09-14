package com.xglab.streamervoiceanimator;

final class AvatarFrame {
    final boolean eyesClosed;
    final boolean mouthOpen;
    final float level;
    final float shakeX;
    final float shakeY;

    AvatarFrame(boolean eyesClosed, boolean mouthOpen, float level, float shakeX, float shakeY) {
        this.eyesClosed = eyesClosed;
        this.mouthOpen = mouthOpen;
        this.level = level;
        this.shakeX = shakeX;
        this.shakeY = shakeY;
    }
}
