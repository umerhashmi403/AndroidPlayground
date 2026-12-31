package app.settingsgate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import org.junit.Test;

public class WorkersTest {

    @Test
    public void keepsOrderAndDropsWhatComesAfterClosing() throws Exception {
        ExecutorService w = Workers.single();
        List<Integer> done = Collections.synchronizedList(new ArrayList<>());
        List<Integer> want = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            final int n = i;
            want.add(n);
            w.execute(() -> done.add(n));
        }
        w.shutdown();
        w.execute(() -> done.add(-1)); // an ordinary executor throws here
        assertTrue(w.awaitTermination(5, TimeUnit.SECONDS));
        assertEquals(want, done); // what was handed over in time still ran, in order
    }
}
