package io.github.qmryqmm.hyperopen.util;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

/**
 * 纯 Java Android 二进制 XML（ABX\0）与标准 UTF-8 XML 解码器。
 * 供 Root 兜底读取 `/data/system_ce/<uid>/shortcut_service/packages/*.xml` 与 JVM 单元测试共用。
 */
public final class AbxXmlDecoder {

    public static final int FLAG_DYNAMIC = 0x1;
    public static final int FLAG_PINNED = 0x2;
    public static final int FLAG_HAS_ICON_RES = 0x4;
    public static final int FLAG_HAS_ICON_FILE = 0x8;
    public static final int FLAG_MANIFEST = 0x20;
    public static final int FLAG_DISABLED = 0x40;

    private static final int TOKEN_START_DOCUMENT = 0;
    private static final int TOKEN_END_DOCUMENT = 1;
    private static final int TOKEN_START_TAG = 2;
    private static final int TOKEN_END_TAG = 3;
    private static final int TOKEN_TEXT = 4;
    private static final int TOKEN_CDSECT = 5;
    private static final int TOKEN_ATTRIBUTE = 15;

    private static final int TYPE_NULL = 0x10;
    private static final int TYPE_STRING = 0x20;
    private static final int TYPE_STRING_INTERNED = 0x30;
    private static final int TYPE_BYTES_HEX = 0x40;
    private static final int TYPE_BYTES_BASE64 = 0x50;
    private static final int TYPE_INT = 0x60;
    private static final int TYPE_INT_HEX = 0x70;
    private static final int TYPE_LONG = 0x80;
    private static final int TYPE_LONG_HEX = 0x90;
    private static final int TYPE_FLOAT = 0xA0;
    private static final int TYPE_DOUBLE = 0xB0;
    private static final int TYPE_BOOLEAN_TRUE = 0xC0;
    private static final int TYPE_BOOLEAN_FALSE = 0xD0;

    private AbxXmlDecoder() {}

    /** 轻量 XML DOM 节点。 */
    public static final class XmlNode {
        public final String tag;
        public final Map<String, String> attrs = new LinkedHashMap<>();
        public final List<XmlNode> children = new ArrayList<>();
        public String text = "";

        public XmlNode(String tag) {
            this.tag = tag == null ? "" : tag;
        }

        public List<XmlNode> childrenNamed(String name) {
            List<XmlNode> out = new ArrayList<>();
            for (XmlNode c : children) {
                if (name.equals(c.tag)) {
                    out.add(c);
                }
            }
            return out;
        }

        public XmlNode firstChild(String name) {
            for (XmlNode c : children) {
                if (name.equals(c.tag)) {
                    return c;
                }
            }
            return null;
        }

        public String attr(String name) {
            String v = attrs.get(name);
            return v != null ? v : "";
        }
    }

    /** 持久化 Extra 参数条目。 */
    public static final class ParsedExtra {
        public final String type;
        public final String name;
        public final String value;

        public ParsedExtra(String type, String name, String value) {
            this.type = type == null ? "string" : type;
            this.name = name == null ? "" : name;
            this.value = value == null ? "" : value;
        }
    }

    /** 从 package shortcut XML 解析出的单条系统快捷方式记录。 */
    public static final class ParsedShortcutRecord {
        public String packageName = "";
        public int userId = 0;
        public String shortcutId = "";
        public String title = "";
        public String text = "";
        public int titleResId = 0;
        public int flags = 0;
        public int rank = 0;
        public int iconResId = 0;
        public String iconResName = "";
        public String bitmapPath = "";
        public String intentBase = "";
        public final List<ParsedExtra> extras = new ArrayList<>();

        public boolean isPinned() {
            return (flags & FLAG_PINNED) != 0;
        }

        public boolean isDynamic() {
            return (flags & FLAG_DYNAMIC) != 0;
        }

        public boolean isManifest() {
            return (flags & FLAG_MANIFEST) != 0;
        }

        public boolean hasBitmapIcon() {
            return (flags & FLAG_HAS_ICON_FILE) != 0 || (bitmapPath != null && !bitmapPath.isEmpty());
        }
    }

    /** 按 ShortcutService 标记过滤：排除禁用项，仅保留动态/固定/静态三类。 */
    public static boolean shouldInclude(int flags) {
        return (flags & FLAG_DISABLED) == 0
                && (flags & (FLAG_DYNAMIC | FLAG_PINNED | FLAG_MANIFEST)) != 0;
    }

    /** 解析 ABX\0 二进制 XML 或普通 UTF-8 XML 字节流为根节点树。 */
    public static XmlNode parse(byte[] raw) throws IOException {
        if (raw == null || raw.length == 0) {
            throw new IOException("Empty XML payload");
        }
        if (isAbxBinary(raw)) {
            return parseAbx(raw);
        }
        return parsePlainXml(raw);
    }

    public static boolean isAbxBinary(byte[] raw) {
        return raw != null && raw.length >= 4
                && raw[0] == 'A' && raw[1] == 'B' && raw[2] == 'X' && raw[3] == 0;
    }

    /** 从 `<package>` XML 字节流提取当前包下的全部启用快捷方式记录。 */
    public static List<ParsedShortcutRecord> parsePackageShortcuts(
            byte[] xmlBytes,
            String fallbackPkg,
            int userId) throws IOException {
        XmlNode root = parse(xmlBytes);
        XmlNode pkgNode = "package".equals(root.tag) ? root : root.firstChild("package");
        if (pkgNode == null) {
            return new ArrayList<>();
        }
        String pkg = pkgNode.attr("name").trim();
        if (pkg.isEmpty()) {
            pkg = fallbackPkg == null ? "" : fallbackPkg.trim();
        }
        List<ParsedShortcutRecord> out = new ArrayList<>();
        for (XmlNode scNode : pkgNode.childrenNamed("shortcut")) {
            int flags = parseIntSafe(scNode.attr("flags"), 0);
            if (!shouldInclude(flags)) {
                continue;
            }
            String id = scNode.attr("id").trim();
            if (id.isEmpty()) {
                continue;
            }
            ParsedShortcutRecord rec = new ParsedShortcutRecord();
            rec.packageName = pkg;
            rec.userId = userId;
            rec.shortcutId = id;
            rec.title = scNode.attr("title").trim();
            rec.text = scNode.attr("text").trim();
            rec.titleResId = parseIntSafe(scNode.attr("titleid"), 0);
            rec.flags = flags;
            rec.rank = parseIntSafe(scNode.attr("rank"), 0);
            rec.iconResId = parseIntSafe(scNode.attr("icon-res"), 0);
            rec.iconResName = scNode.attr("icon-resname").trim();
            rec.bitmapPath = scNode.attr("bitmap-path").trim();

            XmlNode intentNode = scNode.firstChild("intent");
            if (intentNode != null) {
                rec.intentBase = intentNode.attr("intent-base").trim();
                XmlNode extrasNode = intentNode.firstChild("extras");
                if (extrasNode != null) {
                    for (XmlNode exNode : extrasNode.children) {
                        String exName = exNode.attr("name").trim();
                        if (exName.isEmpty()) continue;
                        String val = exNode.attrs.containsKey("value")
                                ? exNode.attr("value")
                                : (exNode.text != null ? exNode.text.trim() : "");
                        rec.extras.add(new ParsedExtra(exNode.tag, exName, val));
                    }
                }
            }
            out.add(rec);
        }
        return out;
    }

    private static XmlNode parseAbx(byte[] data) throws IOException {
        AbxReader r = new AbxReader(data);
        List<String> interned = new ArrayList<>();
        XmlNode syntheticRoot = new XmlNode("");
        Deque<XmlNode> stack = new ArrayDeque<>();
        stack.push(syntheticRoot);

        while (r.hasRemaining()) {
            int b = r.readUnsignedByte();
            int token = b & 0x0F;
            int dtype = b & 0xF0;

            if (token == TOKEN_START_DOCUMENT) {
                continue;
            }
            if (token == TOKEN_END_DOCUMENT) {
                break;
            }
            if (token == TOKEN_START_TAG) {
                String tagName = r.readInternedString(interned);
                XmlNode node = new XmlNode(tagName);
                XmlNode parent = stack.peek();
                if (parent != null) {
                    parent.children.add(node);
                }
                stack.push(node);
                continue;
            }
            if (token == TOKEN_END_TAG) {
                r.readInternedString(interned);
                if (stack.size() > 1) {
                    stack.pop();
                }
                continue;
            }
            if (token == TOKEN_ATTRIBUTE) {
                String attrName = r.readInternedString(interned);
                String attrVal = readAttributeValue(r, dtype, interned);
                XmlNode current = stack.peek();
                if (current != null && attrVal != null) {
                    current.attrs.put(attrName, attrVal);
                }
                continue;
            }
            if (token >= TOKEN_TEXT && token <= 10) {
                String text = r.readString();
                if (token == TOKEN_TEXT || token == TOKEN_CDSECT) {
                    XmlNode current = stack.peek();
                    if (current != null && text != null && !text.isEmpty()) {
                        current.text = current.text.isEmpty() ? text : (current.text + text);
                    }
                }
                continue;
            }
            throw new IOException("Unknown ABX token: " + token + " at pos=" + (r.pos - 1));
        }

        if (syntheticRoot.children.isEmpty()) {
            throw new IOException("ABX document has no root element");
        }
        return syntheticRoot.children.get(0);
    }

    private static String readAttributeValue(AbxReader r, int dtype, List<String> interned) throws IOException {
        switch (dtype) {
            case TYPE_NULL:
                return null;
            case TYPE_STRING:
                return r.readString();
            case TYPE_STRING_INTERNED:
                return r.readInternedString(interned);
            case TYPE_BYTES_HEX: {
                byte[] bytes = r.readBytes();
                StringBuilder sb = new StringBuilder(bytes.length * 2);
                for (byte value : bytes) {
                    sb.append(Character.forDigit((value >> 4) & 0xF, 16));
                    sb.append(Character.forDigit(value & 0xF, 16));
                }
                return sb.toString();
            }
            case TYPE_BYTES_BASE64: {
                byte[] bytes = r.readBytes();
                return Base64.getEncoder().encodeToString(bytes);
            }
            case TYPE_INT:
                return Integer.toString(r.readInt());
            case TYPE_INT_HEX:
                return Long.toString(r.readInt() & 0xFFFFFFFFL);
            case TYPE_LONG:
                return Long.toString(r.readLong());
            case TYPE_LONG_HEX:
                return Long.toUnsignedString(r.readLong());
            case TYPE_FLOAT:
                return Float.toString(r.readFloat());
            case TYPE_DOUBLE:
                return Double.toString(r.readDouble());
            case TYPE_BOOLEAN_TRUE:
                return "true";
            case TYPE_BOOLEAN_FALSE:
                return "false";
            default:
                throw new IOException("Unsupported ABX attribute dtype: 0x" + Integer.toHexString(dtype));
        }
    }

    private static XmlNode parsePlainXml(byte[] raw) throws IOException {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            try {
                factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
                factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
                factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            } catch (Throwable ignored) {}
            factory.setExpandEntityReferences(false);
            Document doc = factory.newDocumentBuilder().parse(new ByteArrayInputStream(raw));
            Element root = doc.getDocumentElement();
            if (root == null) {
                throw new IOException("Empty XML root element");
            }
            return convertDomElement(root);
        } catch (IOException ioe) {
            throw ioe;
        } catch (Throwable t) {
            throw new IOException("Plain XML parse failed: " + t.getMessage(), t);
        }
    }

    private static XmlNode convertDomElement(Element el) {
        XmlNode node = new XmlNode(el.getTagName());
        NamedNodeMap attrMap = el.getAttributes();
        if (attrMap != null) {
            for (int i = 0; i < attrMap.getLength(); i++) {
                Node attr = attrMap.item(i);
                if (attr != null) {
                    node.attrs.put(attr.getNodeName(), attr.getNodeValue() != null ? attr.getNodeValue() : "");
                }
            }
        }
        StringBuilder textBuilder = new StringBuilder();
        NodeList children = el.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child instanceof Element) {
                node.children.add(convertDomElement((Element) child));
            } else if (child.getNodeType() == Node.TEXT_NODE || child.getNodeType() == Node.CDATA_SECTION_NODE) {
                String content = child.getTextContent();
                if (content != null) {
                    textBuilder.append(content);
                }
            }
        }
        node.text = textBuilder.toString();
        return node;
    }

    private static int parseIntSafe(String raw, int fallback) {
        if (raw == null) return fallback;
        String s = raw.trim();
        if (s.isEmpty()) return fallback;
        try {
            if (s.startsWith("0x") || s.startsWith("0X")) {
                return (int) Long.parseLong(s.substring(2), 16);
            }
            return Integer.parseInt(s);
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private static final class AbxReader {
        private final byte[] data;
        private int pos = 4; // skip "ABX\0"

        AbxReader(byte[] data) {
            this.data = data;
        }

        boolean hasRemaining() {
            return pos < data.length;
        }

        private void ensureAvailable(int n) throws IOException {
            if (n < 0 || pos + n > data.length) {
                throw new EOFException("Unexpected end of ABX stream at pos=" + pos + ", need=" + n);
            }
        }

        int readUnsignedByte() throws IOException {
            ensureAvailable(1);
            return data[pos++] & 0xFF;
        }

        int readUnsignedShort() throws IOException {
            ensureAvailable(2);
            int hi = data[pos++] & 0xFF;
            int lo = data[pos++] & 0xFF;
            return (hi << 8) | lo;
        }

        int readInt() throws IOException {
            ensureAvailable(4);
            int v = ByteBuffer.wrap(data, pos, 4).order(ByteOrder.BIG_ENDIAN).getInt();
            pos += 4;
            return v;
        }

        long readLong() throws IOException {
            ensureAvailable(8);
            long v = ByteBuffer.wrap(data, pos, 8).order(ByteOrder.BIG_ENDIAN).getLong();
            pos += 8;
            return v;
        }

        float readFloat() throws IOException {
            ensureAvailable(4);
            float v = ByteBuffer.wrap(data, pos, 4).order(ByteOrder.BIG_ENDIAN).getFloat();
            pos += 4;
            return v;
        }

        double readDouble() throws IOException {
            ensureAvailable(8);
            double v = ByteBuffer.wrap(data, pos, 8).order(ByteOrder.BIG_ENDIAN).getDouble();
            pos += 8;
            return v;
        }

        byte[] readBytes() throws IOException {
            int len = readUnsignedShort();
            ensureAvailable(len);
            byte[] out = new byte[len];
            System.arraycopy(data, pos, out, 0, len);
            pos += len;
            return out;
        }

        String readString() throws IOException {
            int len = readUnsignedShort();
            ensureAvailable(len);
            String s = new String(data, pos, len, StandardCharsets.UTF_8);
            pos += len;
            return s;
        }

        String readInternedString(List<String> interned) throws IOException {
            int idx = readUnsignedShort();
            if (idx == 0xFFFF) {
                String s = readString();
                interned.add(s);
                return s;
            }
            if (idx >= interned.size()) {
                throw new IOException("Invalid ABX interned string index: " + idx);
            }
            return interned.get(idx);
        }
    }
}
