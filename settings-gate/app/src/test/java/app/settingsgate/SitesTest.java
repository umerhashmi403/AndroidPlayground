package app.settingsgate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;

import org.junit.Test;

/** 2.10: what's typed into Blocked sites becomes an entry in Chrome's block list. */
public class SitesTest {

    @Test
    public void addressesBecomeHosts() {
        assertEquals("example.com", Sites.normalize("example.com"));
        assertEquals("example.com", Sites.normalize("  https://www.Example.com/  "));
        assertEquals("example.com", Sites.normalize("http://user@example.com:8080/?q=1#top"));
        assertEquals("m.example.com", Sites.normalize("m.example.com"));
        assertEquals("example.com", Sites.normalize("example.com."));
    }

    @Test
    public void pathsAreKept() {
        assertEquals("youtube.com/shorts", Sites.normalize("https://www.youtube.com/shorts/"));
        assertEquals("reddit.com/r/all", Sites.normalize("reddit.com/r/all?sort=new"));
    }

    @Test
    public void nonSitesAreRefused() {
        assertNull(Sites.normalize(""));
        assertNull(Sites.normalize("   "));
        assertNull(Sites.normalize("localhost"));
        assertNull(Sites.normalize("*"));
        assertNull(Sites.normalize("not a site"));
        assertNull(Sites.normalize("-bad.com"));
        assertNull(Sites.normalize("chrome://settings"));
    }

    @Test
    public void severalAtOnce() {
        assertEquals(Arrays.asList("a.com", "b.org", "c.net/x"),
                Sites.parse("a.com, https://www.b.org\nc.net/x a.com"));
        assertFalse(Sites.hasInvalid("a.com b.org"));
        assertTrue(Sites.hasInvalid("a.com nonsense"));
    }

    @Test
    public void capitalsStayInThePathOnly() {
        // Chrome compares paths with capitals told apart, hosts without.
        assertEquals("youtube.com/@SomeName", Sites.normalize("HTTPS://WWW.YouTube.com/@SomeName"));
        assertEquals("reddit.com/r/AskReddit", Sites.normalize("Reddit.com/r/AskReddit/"));
        assertEquals("example.com", Sites.normalize("EXAMPLE.com"));
        assertEquals(java.util.Arrays.asList("example.com", "youtube.com/@SomeName", "youtube.com/@somename", "a.com/b"),
                Sites.chromeList(java.util.Arrays.asList("example.com", "youtube.com/@SomeName", "a.com/b")));
        assertEquals(java.util.Arrays.asList("youtube.com/Watch?v=AbC", "youtube.com/watch?v=AbC"),
                Sites.chromeList(java.util.Arrays.asList("youtube.com/Watch?v=AbC")));
    }

    @Test
    public void aLinkToOnePageCanBlockJustThatPage() {
        assertEquals("youtube.com/watch?v=AbC", Sites.normalizePage("https://www.youtube.com/watch?v=AbC&t=30s&si=xyz"));
        assertEquals("m.youtube.com/watch?v=AbC", Sites.normalizePage("m.youtube.com/watch?list=L&v=AbC#top"));
        assertEquals("forum.example/show.php?t=123", Sites.normalizePage("forum.example/show.php?t=123&utm_source=mail"));
        // Nothing left that names a page, or nothing to begin with: the address itself.
        assertEquals("youtube.com/@SomeName", Sites.normalizePage("youtube.com/@SomeName?si=abc"));
        assertEquals("youtube.com/shorts", Sites.normalizePage("youtube.com/shorts"));
        assertEquals("example.com", Sites.normalizePage("example.com/?q=1"));
        assertNull(Sites.normalizePage("not a site"));
        assertEquals(java.util.Arrays.asList("youtube.com/watch"), Sites.parse("youtube.com/watch?v=AbC"));
        assertEquals(java.util.Arrays.asList("youtube.com/watch?v=AbC", "a.com"), Sites.parse("youtube.com/watch?v=AbC a.com", true));
    }
}
