package cx.deco.android.features.docs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** documents.copy: the doc header's copy button copies the stored Markdown, untouched. */
class DocCopyTest {
    @Test fun copiesTheMarkdownAsStored() {
        val doc = "# Lançamento\n\n- [x] Fechar o escopo\n- [ ] Ícone novo\n\n[nota](https://chat.decocms.com/n)\n\n```card\n{}\n```\n"
        assertEquals(doc, DocRules.copyable(doc))
    }

    @Test fun nothingToCopyWhileLoadingOrEmpty() {
        assertNull(DocRules.copyable(null))
        assertNull(DocRules.copyable(""))
        assertNull(DocRules.copyable("  \n"))
    }
}
