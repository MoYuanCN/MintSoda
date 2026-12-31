package mint.soda.util.other;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RenameUtilTest {

    @Test
    void getNameUnescapesHtmlEntities() {
        assertEquals("物语系列 外传季&怪物季：业物语 火怜逢我",
                RenameUtil.getName("物语系列 外传季&amp;怪物季：业物语 火怜逢我"));
        assertEquals("A B & C", RenameUtil.getName("A &lt;B&gt; &amp; C"));
        assertEquals("", RenameUtil.getName(" "));
        assertEquals("", RenameUtil.getName(null));
    }

    @Test
    void renameDelUnescapesBeforeStrippingSuffixes() {
        assertEquals("物语系列 外传季&怪物季",
                RenameUtil.renameDel("物语系列 外传季&amp;怪物季 (2024) [tmdbid=123]", false));
    }
}
