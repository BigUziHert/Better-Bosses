package survival.balance.clienttest;

/** Releases the pilot's key bindings once when handing control back to the player. */
final class PilotControls {
    private boolean active;

    void take() { active=true; }

    void release(Runnable releaseKeys) {
        if (!active) return;
        active=false;
        releaseKeys.run();
    }
}
