package io.github.qmryqmm.hyperopen.util;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 验证 AbxXmlDecoder 对 Android ABX 二进制 XML、普通 UTF-8 XML 及快捷方式标记过滤的正确性。 */
public class AbxXmlDecoderTest {

    private static final class AbxBuilder {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private final List<String> interned = new ArrayList<>();

        AbxBuilder() {
            out.write('A');
            out.write('B');
            out.write('X');
            out.write(0);
            out.write(0x10); // START_DOCUMENT
        }

        private void writeU16(int v) {
            out.write((v >> 8) & 0xFF);
            out.write(v & 0xFF);
        }

        private void writeRawStr(String s) {
            byte[] b = s.getBytes(StandardCharsets.UTF_8);
            writeU16(b.length);
            out.write(b, 0, b.length);
        }

        private void writeInterned(String s) {
            int idx = interned.indexOf(s);
            if (idx >= 0) {
                writeU16(idx);
            } else {
                writeU16(0xFFFF);
                writeRawStr(s);
                interned.add(s);
            }
        }

        AbxBuilder startTag(String name) {
            out.write(0x10 | 2); // START_TAG
            writeInterned(name);
            return this;
        }

        AbxBuilder endTag(String name) {
            out.write(0x10 | 3); // END_TAG
            writeInterned(name);
            return this;
        }

        AbxBuilder attrString(String name, String val) {
            out.write(0x20 | 15); // ATTRIBUTE + TYPE_STRING
            writeInterned(name);
            writeRawStr(val);
            return this;
        }

        AbxBuilder attrInterned(String name, String val) {
            out.write(0x30 | 15); // ATTRIBUTE + TYPE_STRING_INTERNED
            writeInterned(name);
            writeInterned(val);
            return this;
        }

        AbxBuilder attrInt(String name, int val) {
            out.write(0x60 | 15); // ATTRIBUTE + TYPE_INT
            writeInterned(name);
            byte[] b = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(val).array();
            out.write(b, 0, 4);
            return this;
        }

        AbxBuilder attrLong(String name, long val) {
            out.write(0x80 | 15); // ATTRIBUTE + TYPE_LONG
            writeInterned(name);
            byte[] b = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putLong(val).array();
            out.write(b, 0, 8);
            return this;
        }

        AbxBuilder attrBool(String name, boolean val) {
            out.write((val ? 0xC0 : 0xD0) | 15);
            writeInterned(name);
            return this;
        }

        AbxBuilder text(String txt) {
            out.write(0x10 | 4); // TOKEN_TEXT
            writeRawStr(txt);
            return this;
        }

        byte[] build() {
            out.write(0x10 | 1); // END_DOCUMENT
            return out.toByteArray();
        }
    }

    @Test
    public void decodesSyntheticAbxPackageXmlWithIntentAndExtras() throws IOException {
        byte[] abx = new AbxBuilder()
                .startTag("package")
                    .attrInterned("name", "com.unionpay")
                    .startTag("shortcut")
                        .attrString("id", "scan001")
                        .attrString("title", "扫一扫")
                        .attrInt("flags", 138) // 0x8a: Dynamic(0)|Pinned(2)|IconFile(8)|Disabled(0)|HasRes(0)...
                        .attrInt("rank", 0)
                        .attrString("bitmap-path", "/data/system_ce/0/shortcut_service/bitmaps/com.unionpay/1.png")
                        .startTag("intent")
                            .attrString("intent-base", "upwallet://native/scanCode#Intent;launchFlags=0x34000000;component=com.unionpay/.activity.UPActivityMain;end")
                            .startTag("extras")
                                .startTag("string")
                                    .attrInterned("name", "shortcur_extra")
                                    .text("{\"dest\":\"/upwallet/scan\"}")
                                .endTag("string")
                                .startTag("int")
                                    .attrInterned("name", "scene")
                                    .attrInt("value", 2)
                                .endTag("int")
                                .startTag("boolean")
                                    .attrInterned("name", "direct")
                                    .attrBool("value", true)
                                .endTag("boolean")
                            .endTag("extras")
                        .endTag("intent")
                    .endTag("shortcut")
                    .startTag("shortcut")
                        .attrString("id", "disabled_one")
                        .attrString("title", "已禁用")
                        .attrInt("flags", 0x42) // Pinned | Disabled
                    .endTag("shortcut")
                    .startTag("shortcut")
                        .attrString("id", "cached_only")
                        .attrString("title", "仅缓存会话")
                        .attrInt("flags", 0x4000) // Cached conversation only
                    .endTag("shortcut")
                .endTag("package")
                .build();

        assertTrue(AbxXmlDecoder.isAbxBinary(abx));
        List<AbxXmlDecoder.ParsedShortcutRecord> records =
                AbxXmlDecoder.parsePackageShortcuts(abx, "fallback.pkg", 0);

        assertEquals(1, records.size());
        AbxXmlDecoder.ParsedShortcutRecord rec = records.get(0);
        assertEquals("com.unionpay", rec.packageName);
        assertEquals("scan001", rec.shortcutId);
        assertEquals("扫一扫", rec.title);
        assertTrue(rec.isPinned());
        assertFalse(rec.isDynamic());
        assertTrue(rec.hasBitmapIcon());
        assertEquals("upwallet://native/scanCode#Intent;launchFlags=0x34000000;component=com.unionpay/.activity.UPActivityMain;end", rec.intentBase);
        assertEquals(3, rec.extras.size());
        assertEquals("string", rec.extras.get(0).type);
        assertEquals("shortcur_extra", rec.extras.get(0).name);
        assertEquals("{\"dest\":\"/upwallet/scan\"}", rec.extras.get(0).value);
        assertEquals("int", rec.extras.get(1).type);
        assertEquals("2", rec.extras.get(1).value);
        assertEquals("boolean", rec.extras.get(2).type);
        assertEquals("true", rec.extras.get(2).value);
    }

    @Test
    public void decodesPlainUtf8XmlFallback() throws IOException {
        String xml = "<package name=\"com.demo\">"
                + "<shortcut id=\"dyn1\" title=\"动态入口\" flags=\"133\" icon-res=\"12345\">"
                + "<intent intent-base=\"#Intent;component=com.demo/.Main;end\"/>"
                + "</shortcut>"
                + "</package>";
        byte[] raw = xml.getBytes(StandardCharsets.UTF_8);
        assertFalse(AbxXmlDecoder.isAbxBinary(raw));

        List<AbxXmlDecoder.ParsedShortcutRecord> records =
                AbxXmlDecoder.parsePackageShortcuts(raw, "com.demo", 999);
        assertEquals(1, records.size());
        AbxXmlDecoder.ParsedShortcutRecord rec = records.get(0);
        assertEquals("com.demo", rec.packageName);
        assertEquals(999, rec.userId);
        assertEquals("dyn1", rec.shortcutId);
        assertEquals("动态入口", rec.title);
        assertTrue(rec.isDynamic());
        assertFalse(rec.isPinned());
        assertEquals(12345, rec.iconResId);
    }

    @Test
    public void flagFilterMatchesHyperOsBitmasks() {
        assertTrue(AbxXmlDecoder.shouldInclude(0x85));  // dynamic + iconRes
        assertTrue(AbxXmlDecoder.shouldInclude(0x8a));  // pinned + iconFile
        assertTrue(AbxXmlDecoder.shouldInclude(0x8b));  // dynamic + pinned + iconFile
        assertTrue(AbxXmlDecoder.shouldInclude(0x1a4)); // manifest + iconRes
        assertFalse(AbxXmlDecoder.shouldInclude(0x42)); // disabled + pinned
        assertFalse(AbxXmlDecoder.shouldInclude(0x4000)); // cached only
    }
}
