package com.pvpreview.model;

public class CoachMessage {
    public String role; // "user", "assistant", "system"
    public String text;
    public long timestampMs;
    public String matchContext; // e.g. "SpearMace vs Player (Loss)" for session chat

    public CoachMessage() {
    }

    public CoachMessage(String role, String text, long timestampMs) {
        this.role = role;
        this.text = text;
        this.timestampMs = timestampMs;
    }

    public CoachMessage(String role, String text, long timestampMs, String matchContext) {
        this.role = role;
        this.text = text;
        this.timestampMs = timestampMs;
        this.matchContext = matchContext;
    }
}
