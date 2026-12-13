package local.arcvolume;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

/** Learns a uniformly spaced scale from integer CEC percentages, conservatively. */
public final class VolumeScale {
    private final ArrayDeque<Integer> recent = new ArrayDeque<>();
    private int maximum;

    public VolumeScale(int initialMaximum) { maximum = initialMaximum; }
    public int maximum() { return maximum; }
    public int display(int percent) {
        return Math.round(Math.max(0, Math.min(100, percent)) * maximum / 100f);
    }

    public boolean observe(int percent) {
        if (percent <= 0 || percent >= 100) return false;
        if (!recent.isEmpty() && recent.peekLast() == percent) return false;
        recent.addLast(percent);
        if (recent.size() > 48) recent.removeFirst();
        Set<Integer> samples = new HashSet<>(recent);
        if (samples.size() < 6) return false;
        int onlyCandidate = 0;
        int count = 0;
        // High-resolution or nonlinear scales cannot be inferred reliably this way.
        for (int candidate = 8; candidate <= 50; candidate++) {
            boolean fits = true;
            for (int sample : samples) {
                int index = Math.round(sample * candidate / 100f);
                if ((index * 100 / candidate) != sample) { fits = false; break; }
            }
            if (fits) { onlyCandidate = candidate; count++; }
        }
        if (count != 1 || maximum == onlyCandidate) return false;
        maximum = onlyCandidate;
        return true;
    }
}
