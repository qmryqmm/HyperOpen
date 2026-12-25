// 指纹图标市场二进制格式魔数校验、宽高/帧数解析与推荐参数校验
import { ValidationError, validateUploadMetadata } from "./validator.js";

export const MAX_FOD_ICON_BYTES = 8 * 1024 * 1024;
export const MAX_FOD_MULTIPART_BYTES = MAX_FOD_ICON_BYTES + 64 * 1024;
export const MIN_FOD_DIM = 16;
export const MAX_FOD_DIM = 2048;

const MAX_GIF_PARSE_STEPS = 4096;
const MAX_WEBP_CHUNKS = 2048;

function readU16LE(bytes, offset) {
  return bytes[offset] | (bytes[offset + 1] << 8);
}

function readU16BE(bytes, offset) {
  return (bytes[offset] << 8) | bytes[offset + 1];
}

function readU24LE(bytes, offset) {
  return bytes[offset] | (bytes[offset + 1] << 8) | (bytes[offset + 2] << 16);
}

function readU32LE(bytes, offset) {
  return (
    (bytes[offset] |
      (bytes[offset + 1] << 8) |
      (bytes[offset + 2] << 16) |
      (bytes[offset + 3] << 24)) >>>
    0
  );
}

function readU32BE(bytes, offset) {
  return (
    ((bytes[offset] << 24) |
      (bytes[offset + 1] << 16) |
      (bytes[offset + 2] << 8) |
      bytes[offset + 3]) >>>
    0
  );
}

function readAscii(bytes, offset, length) {
  if (offset + length > bytes.length) return "";
  let out = "";
  for (let i = 0; i < length; i++) {
    out += String.fromCharCode(bytes[offset + i]);
  }
  return out;
}

function clampNumber(raw, min, max, fallback, label) {
  if (raw === undefined || raw === null || raw === "") {
    return fallback;
  }
  const n = Number(raw);
  if (!Number.isFinite(n)) {
    throw new ValidationError(`${label} 必须是有效数值`);
  }
  return Math.max(min, Math.min(max, n));
}

function clampInt(raw, min, max, fallback, label) {
  return Math.round(clampNumber(raw, min, max, fallback, label));
}

function assertDimensions(width, height, formatName) {
  if (
    !Number.isInteger(width) ||
    !Number.isInteger(height) ||
    width < MIN_FOD_DIM ||
    height < MIN_FOD_DIM
  ) {
    throw new ValidationError(`${formatName} 尺寸过小或已损坏（至少 ${MIN_FOD_DIM}×${MIN_FOD_DIM} px）`);
  }
  if (width > MAX_FOD_DIM || height > MAX_FOD_DIM) {
    throw new ValidationError(`${formatName} 分辨率超出上限（最大 ${MAX_FOD_DIM}×${MAX_FOD_DIM} px）`);
  }
}

function parsePng(bytes) {
  if (bytes.length < 24) {
    throw new ValidationError("PNG 文件不完整");
  }
  if (readAscii(bytes, 12, 4) !== "IHDR") {
    throw new ValidationError("PNG 文件缺少有效的 IHDR 块");
  }
  const width = readU32BE(bytes, 16);
  const height = readU32BE(bytes, 20);
  assertDimensions(width, height, "PNG");
  return {
    mimeType: "image/png",
    fileExt: "png",
    isAnimated: false,
    width,
    height,
    frameCount: 1,
    durationMs: 0,
  };
}

function parseJpeg(bytes) {
  let offset = 2;
  let steps = 0;
  while (offset + 4 <= bytes.length && steps++ < 4096) {
    while (offset < bytes.length && bytes[offset] !== 0xff) {
      offset++;
    }
    while (offset < bytes.length && bytes[offset] === 0xff) {
      offset++;
    }
    if (offset >= bytes.length) break;
    const marker = bytes[offset++];
    if (marker === 0xd9 || marker === 0xda) {
      // EOI / SOS：不再继续向图像扫描数据内解析
      break;
    }
    if (marker === 0x01 || (marker >= 0xd0 && marker <= 0xd8)) {
      continue;
    }
    if (offset + 2 > bytes.length) break;
    const segLen = readU16BE(bytes, offset);
    if (segLen < 2 || offset + segLen > bytes.length) break;

    if (
      marker === 0xc0 ||
      marker === 0xc1 ||
      marker === 0xc2
    ) {
      if (segLen < 7) {
        throw new ValidationError("JPEG SOF 段已损坏");
      }
      const height = readU16BE(bytes, offset + 3);
      const width = readU16BE(bytes, offset + 5);
      assertDimensions(width, height, "JPEG");
      return {
        mimeType: "image/jpeg",
        fileExt: "jpg",
        isAnimated: false,
        width,
        height,
        frameCount: 1,
        durationMs: 0,
      };
    }
    offset += segLen;
  }
  throw new ValidationError("无法解析 JPEG 尺寸，请确认文件完整");
}

function skipGifSubBlocks(bytes, pos) {
  let p = pos;
  let guard = 0;
  while (p < bytes.length && guard++ < MAX_GIF_PARSE_STEPS) {
    const blockSize = bytes[p++];
    if (blockSize === 0) {
      return p;
    }
    p += blockSize;
    if (p > bytes.length) {
      return bytes.length;
    }
  }
  return bytes.length;
}

function parseGif(bytes) {
  if (bytes.length < 14) {
    throw new ValidationError("GIF 文件不完整");
  }
  const width = readU16LE(bytes, 6);
  const height = readU16LE(bytes, 8);
  assertDimensions(width, height, "GIF");

  const packed = bytes[10];
  let pos = 13;
  if (packed & 0x80) {
    const gctSize = 3 * (1 << ((packed & 0x07) + 1));
    pos += gctSize;
  }

  let frameCount = 0;
  let durationMs = 0;
  let pendingDelayMs = 100;
  let steps = 0;

  while (pos < bytes.length && steps++ < MAX_GIF_PARSE_STEPS) {
    const intro = bytes[pos++];
    if (intro === 0x3b) {
      // Trailer
      break;
    }
    if (intro === 0x21) {
      // Extension block
      if (pos >= bytes.length) break;
      const label = bytes[pos++];
      if (label === 0xf9 && pos + 5 <= bytes.length) {
        const blockSize = bytes[pos];
        if (blockSize === 4 && pos + 6 <= bytes.length) {
          const delayCs = readU16LE(bytes, pos + 2);
          pendingDelayMs = delayCs <= 1 ? 100 : delayCs * 10;
        }
      }
      pos = skipGifSubBlocks(bytes, pos);
      continue;
    }
    if (intro === 0x2c) {
      // Image Descriptor
      if (pos + 9 > bytes.length) break;
      const imgPacked = bytes[pos + 8];
      pos += 9;
      if (imgPacked & 0x80) {
        const lctSize = 3 * (1 << ((imgPacked & 0x07) + 1));
        pos += lctSize;
      }
      if (pos >= bytes.length) break;
      pos++; // LZW min code size
      pos = skipGifSubBlocks(bytes, pos);
      frameCount++;
      durationMs += pendingDelayMs;
      pendingDelayMs = 100;
      continue;
    }
    break;
  }

  if (frameCount < 1) {
    throw new ValidationError("GIF 文件不包含有效图像帧");
  }
  const isAnimated = frameCount > 1;
  return {
    mimeType: "image/gif",
    fileExt: "gif",
    isAnimated,
    width,
    height,
    frameCount,
    durationMs: isAnimated ? Math.max(0, durationMs) : 0,
  };
}

function parseWebp(bytes) {
  if (bytes.length < 20) {
    throw new ValidationError("WebP 文件不完整");
  }
  let width = 0;
  let height = 0;
  let hasAnimFlag = false;
  let hasAnimChunk = false;
  let anmfCount = 0;
  let anmfDurationMs = 0;

  let pos = 12;
  let chunks = 0;
  while (pos + 8 <= bytes.length && chunks++ < MAX_WEBP_CHUNKS) {
    const fourCc = readAscii(bytes, pos, 4);
    const chunkSize = readU32LE(bytes, pos + 4);
    const dataStart = pos + 8;
    const dataEnd = dataStart + chunkSize;
    if (dataEnd > bytes.length) break;

    if (fourCc === "VP8X" && chunkSize >= 10) {
      const flags = bytes[dataStart];
      if (flags & 0x02) {
        hasAnimFlag = true;
      }
      if (width === 0 || height === 0) {
        width = readU24LE(bytes, dataStart + 4) + 1;
        height = readU24LE(bytes, dataStart + 7) + 1;
      }
    } else if (fourCc === "VP8 " && chunkSize >= 10 && (width === 0 || height === 0)) {
      if (
        bytes[dataStart + 3] === 0x9d &&
        bytes[dataStart + 4] === 0x01 &&
        bytes[dataStart + 5] === 0x2a
      ) {
        width = readU16LE(bytes, dataStart + 6) & 0x3fff;
        height = readU16LE(bytes, dataStart + 8) & 0x3fff;
      }
    } else if (fourCc === "VP8L" && chunkSize >= 5 && (width === 0 || height === 0)) {
      if (bytes[dataStart] === 0x2f) {
        const b1 = bytes[dataStart + 1];
        const b2 = bytes[dataStart + 2];
        const b3 = bytes[dataStart + 3];
        const b4 = bytes[dataStart + 4];
        width = 1 + (((b2 & 0x3f) << 8) | b1);
        height = 1 + (((b4 & 0x0f) << 10) | (b3 << 2) | ((b2 & 0xc0) >> 6));
      }
    } else if (fourCc === "ANIM") {
      hasAnimChunk = true;
    } else if (fourCc === "ANMF" && chunkSize >= 16) {
      hasAnimChunk = true;
      anmfCount++;
      const dur = readU24LE(bytes, dataStart + 12);
      anmfDurationMs += dur <= 10 ? 100 : dur;
    }

    pos = dataEnd + (chunkSize & 1);
  }

  assertDimensions(width, height, "WebP");
  const isAnimated = (hasAnimFlag || hasAnimChunk) && anmfCount !== 1;
  const frameCount = isAnimated ? Math.max(2, anmfCount) : 1;
  return {
    mimeType: "image/webp",
    fileExt: "webp",
    isAnimated,
    width,
    height,
    frameCount,
    durationMs: isAnimated ? Math.max(0, anmfDurationMs) : 0,
  };
}

/** 校验指纹图标二进制文件内容与魔数，解析 MIME、扩展名、宽高、帧数与总时长。 */
export function validateFodIconBinary(bytes) {
  if (!(bytes instanceof Uint8Array)) {
    throw new ValidationError("图标文件数据无效");
  }
  if (bytes.byteLength < 16) {
    throw new ValidationError("图标文件为空或已损坏");
  }
  if (bytes.byteLength > MAX_FOD_ICON_BYTES) {
    throw new ValidationError("指纹图标文件超过 8 MB 上限", 413);
  }

  // PNG: 89 50 4E 47 0D 0A 1A 0A
  if (
    bytes[0] === 0x89 &&
    bytes[1] === 0x50 &&
    bytes[2] === 0x4e &&
    bytes[3] === 0x47 &&
    bytes[4] === 0x0d &&
    bytes[5] === 0x0a &&
    bytes[6] === 0x1a &&
    bytes[7] === 0x0a
  ) {
    return parsePng(bytes);
  }

  // JPEG: FF D8 FF
  if (bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff) {
    return parseJpeg(bytes);
  }

  // GIF87a / GIF89a
  const gifSig = readAscii(bytes, 0, 6);
  if (gifSig === "GIF87a" || gifSig === "GIF89a") {
    return parseGif(bytes);
  }

  // WebP: RIFF....WEBP
  if (readAscii(bytes, 0, 4) === "RIFF" && readAscii(bytes, 8, 4) === "WEBP") {
    return parseWebp(bytes);
  }

  throw new ValidationError("仅支持 PNG、JPEG、WebP、GIF 或动态 WebP 图片格式");
}

/** 校验指纹图标市场上传元数据与推荐显示/播放参数。 */
export function validateFodIconMeta(body, { allowEmptyAuthor = false } = {}) {
  const base = validateUploadMetadata(body, { allowEmptyAuthor });
  return {
    ...base,
    recScale: clampNumber(body.recScale, 0.5, 2.5, 1.0, "recScale"),
    recAlpha: clampNumber(body.recAlpha, 0.1, 1.0, 1.0, "recAlpha"),
    recCropShape: clampInt(body.recCropShape, 0, 1, 0, "recCropShape"),
    recGifPlayMode: clampInt(body.recGifPlayMode, 0, 1, 0, "recGifPlayMode"),
    recGifSpeed: clampNumber(body.recGifSpeed, 0.5, 2.0, 1.0, "recGifSpeed"),
    recGifMaxFps: clampInt(body.recGifMaxFps, 8, 30, 20, "recGifMaxFps"),
  };
}
