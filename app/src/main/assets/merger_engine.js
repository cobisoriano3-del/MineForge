(function (root) {
  "use strict";

  var JSZipRef = root.JSZip || (typeof require === "function" ? require("./jszip.min.js") : null);

  var SHARED_REGISTRY_FILES = new Set([
    "blocks.json",
    "textures/item_texture.json",
    "textures/terrain_texture.json",
    "textures/flipbook_textures.json",
    "sounds.json",
    "sounds/sound_definitions.json",
    "biomes_client.json",
    "ui/_ui_defs.json",
    "ui/_global_variables.json",
    "texts/languages.json",
    "item_catalog/crafting_item_catalog.json",
    "functions/tick.json",
    "textures/textures_list.json"
  ]);

  var ALL_PACK_OPTIONS = [
    "MOD_OBJECTS",
    "WORLD_TEXTURES",
    "TEXTURES",
    "ANIMATIONS",
    "USER_TEXTURE_INTERFACE",
    "SOUNDS",
    "PLAYER_ABILITY_SCRIPT",
    "SCRIPT"
  ];

  var BASE_PLAYER_MOVEMENT_ANIM_RE = /(^|[._])(walk|walking|move|moving|jump|jumping|sprint|sprinting|sneak|sneaking|crouch|crouching|idle|stand|standing|bob|swim|swimming|glide|gliding|fly|flying|crawl|crawling|climb|climbing|ride|riding|sleep|sleeping|look_at_target|cape|first_person_base_pose|first_person_walk|first_person_breathing_bob|first_person_attack|first_person_crossbow|first_person_shield|first_person_map|first_person_swap|third_person|base_pose|humanoid|holding|holding_heavy_core|use_item_progress|attack|bow_and_arrow|crossbow_hold|crossbow_charge|shield_block|charging|brandish_spear|spyglass|tooting_horn|brush|mining|hurt|die|death|root)([._]|$)/i;

  var VANILLA_SOUND_PATH_PREFIXES = [
    "sounds/dig/",
    "sounds/step/",
    "sounds/mob/",
    "sounds/random/",
    "sounds/ambient/",
    "sounds/block/",
    "sounds/damage/",
    "sounds/fire/",
    "sounds/fireworks/",
    "sounds/item/",
    "sounds/liquid/",
    "sounds/minecart/",
    "sounds/music/",
    "sounds/note/",
    "sounds/portal/",
    "sounds/records/",
    "sounds/tile/",
    "sounds/ui/",
    "sounds/vr/",
    "sounds/armor/",
    "sounds/beacon/",
    "sounds/bottle/",
    "sounds/bubble/",
    "sounds/bucket/",
    "sounds/camera/",
    "sounds/chime/",
    "sounds/conduit/",
    "sounds/crossbow/",
    "sounds/elytra/",
    "sounds/enchant/",
    "sounds/entity/",
    "sounds/fall/",
    "sounds/hit/",
    "sounds/jump/",
    "sounds/leashknot/",
    "sounds/pop/",
    "sounds/raid/",
    "sounds/respawn_anchor/",
    "sounds/shield/",
    "sounds/smithing_table/",
    "sounds/trident/",
    "sounds/use/",
    "sounds/weather/"
  ];

  var VANILLA_SOUND_KEY_PREFIXES = [
    "ambient.", "apply_effect.", "armadillo.", "armor.", "beacon.", "block.",
    "bogged.", "bottle.", "breeze.", "brush.", "bubble.", "bubble_column.",
    "bucket.", "camera.", "cauldron.", "chime.", "component.", "conduit.",
    "copper.", "copper_bulb.", "crafter.", "creaking.", "crossbow.", "damage.",
    "dig.", "elytra.", "enchant.", "entity.", "eyeblossom.", "fall.", "fire.",
    "firework.", "game.", "heavy_core.", "hit.", "horn.", "item.", "jump.",
    "leashknot.", "liquid.", "lodestone_compass.", "mace.", "minecart.", "mob.",
    "music.", "note.", "ominous.", "pale_hanging_moss.", "particle.",
    "pick_berries.", "pop.", "portal.", "power.", "raid.", "random.", "record.",
    "resin.", "respawn_anchor.", "sculk.", "shield.", "smithing_table.",
    "sniffer.", "step.", "tile.", "trial_spawner.", "trident.", "ui.", "use.",
    "vault.", "vr.", "weather.", "wind_charge.", "wolf."
  ];

  var CRC32_TABLE = (function () {
    var table = new Uint32Array(256);
    for (var i = 0; i < 256; i++) {
      var c = i;
      for (var k = 0; k < 8; k++) {
        c = (c & 1) ? (0xedb88320 ^ (c >>> 1)) : (c >>> 1);
      }
      table[i] = c >>> 0;
    }
    return table;
  })();

  function computeCrc32(uint8) {
    var crc = 0xffffffff;
    for (var i = 0; i < uint8.length; i++) {
      crc = CRC32_TABLE[(crc ^ uint8[i]) & 0xff] ^ (crc >>> 8);
    }
    return (crc ^ 0xffffffff) >>> 0;
  }

  function generateUuidV4() {
    if (root.crypto && typeof root.crypto.randomUUID === "function") {
      return root.crypto.randomUUID();
    }
    var bytes = new Uint8Array(16);
    if (root.crypto && typeof root.crypto.getRandomValues === "function") {
      root.crypto.getRandomValues(bytes);
    } else {
      for (var i = 0; i < 16; i++) {
        bytes[i] = Math.floor(Math.random() * 256);
      }
    }
    bytes[6] = (bytes[6] & 0x0f) | 0x40;
    bytes[8] = (bytes[8] & 0x3f) | 0x80;
    var hex = [];
    for (var j = 0; j < 16; j++) {
      hex.push((bytes[j] + 0x100).toString(16).substring(1));
    }
    return (
      hex.slice(0, 4).join("") + "-" +
      hex.slice(4, 6).join("") + "-" +
      hex.slice(6, 8).join("") + "-" +
      hex.slice(8, 10).join("") + "-" +
      hex.slice(10, 16).join("")
    );
  }

  function normalizePath(p) {
    return String(p || "")
      .replace(/\\/g, "/")
      .replace(/^\/+/, "")
      .replace(/\/+/g, "/");
  }

  function isIgnoredZipEntry(path) {
    var lower = path.toLowerCase();
    return (
      !lower ||
      lower.indexOf("__macosx/") === 0 ||
      lower.endsWith("/.ds_store") ||
      lower === ".ds_store" ||
      lower.endsWith("/thumbs.db") ||
      lower === "thumbs.db"
    );
  }

  function sanitizePackSlug(name, index) {
    var slug = String(name || ("pack_" + (index + 1)))
      .toLowerCase()
      .replace(/[^a-z0-9]+/g, "_")
      .replace(/^_+|_+$/g, "")
      .slice(0, 20);
    return slug ? slug + "_p" + (index + 1) : "pack_" + (index + 1);
  }

  function sanitizeNamespacePrefix(name, index) {
    var slug = String(name || ("p" + (index + 1)))
      .toLowerCase()
      .replace(/[^a-z0-9]+/g, "")
      .slice(0, 10);
    return (slug || "pack") + (index + 1);
  }

  /**
   * String-aware JSONC sanitizer: strips UTF-8 BOM, // comments, /* comments * /, and trailing commas.
   */
  function sanitizeJsonc(rawText) {
    var text = String(rawText || "");
    var modified = false;
    if (text.charCodeAt(0) === 0xfeff) {
      text = text.slice(1);
      modified = true;
    }

    var out = [];
    var inString = false;
    var escaped = false;
    var len = text.length;

    for (var i = 0; i < len; i++) {
      var ch = text[i];
      var next = i + 1 < len ? text[i + 1] : "";

      if (inString) {
        if (escaped) {
          out.push(ch);
          escaped = false;
        } else if (ch === "\\") {
          out.push(ch);
          escaped = true;
        } else if (ch === "\"") {
          out.push(ch);
          inString = false;
        } else if (ch === "\n" || ch === "\r") {
          // Escape literal newline inside malformed JSON strings
          out.push(ch === "\n" ? "\\n" : "\\r");
          modified = true;
        } else {
          out.push(ch);
        }
        continue;
      }

      if (ch === "\"") {
        inString = true;
        out.push(ch);
      } else if (ch === "/" && next === "/") {
        modified = true;
        i += 2;
        while (i < len && text[i] !== "\n") {
          i++;
        }
        if (i < len && text[i] === "\n") {
          out.push("\n");
        }
      } else if (ch === "/" && next === "*") {
        modified = true;
        i += 2;
        while (i < len - 1 && !(text[i] === "*" && text[i + 1] === "/")) {
          if (text[i] === "\n") out.push("\n");
          i++;
        }
        i++; // skip '/'
      } else {
        out.push(ch);
      }
    }

    // Remove trailing commas before } or ] outside strings
    var pass1 = out.join("");
    var pass2Out = [];
    inString = false;
    escaped = false;
    for (var j = 0; j < pass1.length; j++) {
      var c = pass1[j];
      if (inString) {
        pass2Out.push(c);
        if (escaped) {
          escaped = false;
        } else if (c === "\\") {
          escaped = true;
        } else if (c === "\"") {
          inString = false;
        }
        continue;
      }
      if (c === "\"") {
        inString = true;
        pass2Out.push(c);
        continue;
      }
      if (c === ",") {
        var k = j + 1;
        while (k < pass1.length && /\s/.test(pass1[k])) {
          k++;
        }
        if (k < pass1.length && (pass1[k] === "}" || pass1[k] === "]")) {
          modified = true;
          continue; // drop trailing comma
        }
      }
      pass2Out.push(c);
    }

    return {
      text: pass2Out.join(""),
      wasSanitized: modified
    };
  }

  function tryParseJsonc(rawText) {
    try {
      return { ok: true, value: JSON.parse(rawText), wasSanitized: false, error: null };
    } catch (_ignored) {
      var cleaned = sanitizeJsonc(rawText);
      try {
        return {
          ok: true,
          value: JSON.parse(cleaned.text),
          wasSanitized: cleaned.wasSanitized,
          error: null
        };
      } catch (err) {
        return {
          ok: false,
          value: null,
          wasSanitized: false,
          error: err && err.message ? err.message : "Invalid JSON"
        };
      }
    }
  }

  function normalizeVersionTuple(v) {
    if (Array.isArray(v)) {
      var a = parseInt(v[0], 10);
      var b = parseInt(v[1], 10);
      var c = parseInt(v[2], 10);
      return [
        isNaN(a) ? 1 : a,
        isNaN(b) ? 0 : b,
        isNaN(c) ? 0 : c
      ];
    }
    if (typeof v === "string") {
      var parts = v.trim().split(/[^0-9]+/).filter(Boolean);
      return [
        parseInt(parts[0] || "1", 10) || 1,
        parseInt(parts[1] || "0", 10) || 0,
        parseInt(parts[2] || "0", 10) || 0
      ];
    }
    return [1, 20, 80];
  }

  function compareVersions(a, b) {
    var va = normalizeVersionTuple(a);
    var vb = normalizeVersionTuple(b);
    for (var i = 0; i < 3; i++) {
      if (va[i] !== vb[i]) return va[i] - vb[i];
    }
    return 0;
  }

  function formatVersionTuple(v) {
    var t = normalizeVersionTuple(v);
    return t[0] + "." + t[1] + "." + t[2];
  }

  function parseSemverString(ver) {
    if (typeof ver !== "string") return null;
    var m = ver.trim().match(/^(\d+)\.(\d+)\.(\d+)(?:-(.+))?$/);
    if (!m) return null;
    return {
      major: parseInt(m[1], 10),
      minor: parseInt(m[2], 10),
      patch: parseInt(m[3], 10),
      prerelease: m[4] || null,
      raw: ver.trim()
    };
  }

  function classifySubpackFromManifest(manifest) {
    if (!manifest || !Array.isArray(manifest.modules)) return "UNKNOWN";
    var hasData = false;
    var hasScript = false;
    var hasResources = false;
    var hasSkin = false;
    var hasWorld = false;

    for (var i = 0; i < manifest.modules.length; i++) {
      var t = String((manifest.modules[i] && manifest.modules[i].type) || "").toLowerCase();
      if (t === "data") hasData = true;
      else if (t === "script" || t === "javascript") hasScript = true;
      else if (t === "resources") hasResources = true;
      else if (t === "skin_pack") hasSkin = true;
      else if (t === "world_template") hasWorld = true;
    }

    if (hasWorld) return "WORLD_TEMPLATE";
    if (hasSkin && !hasData && !hasResources) return "SKIN_PACK";
    if (hasData || hasScript) return "BP";
    if (hasResources) return "RP";
    return "UNKNOWN";
  }

  function uint8ToBase64(uint8) {
    var chunkSize = 0x8000;
    var parts = [];
    for (var i = 0; i < uint8.length; i += chunkSize) {
      var slice = uint8.subarray(i, Math.min(i + chunkSize, uint8.length));
      parts.push(String.fromCharCode.apply(null, slice));
    }
    if (typeof btoa === "function") {
      return btoa(parts.join(""));
    }
    return Buffer.from(uint8).toString("base64");
  }

  function base64ToUint8(b64) {
    if (typeof atob === "function") {
      var bin = atob(b64);
      var out = new Uint8Array(bin.length);
      for (var i = 0; i < bin.length; i++) {
        out[i] = bin.charCodeAt(i);
      }
      return out;
    }
    return new Uint8Array(Buffer.from(b64, "base64"));
  }

  function mimeFromImagePath(path) {
    var lower = String(path || "").toLowerCase();
    if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
    if (lower.endsWith(".webp")) return "image/webp";
    if (lower.endsWith(".tga")) return "image/x-tga";
    return "image/png";
  }

  function isPreviewableImage(path) {
    var lower = String(path || "").toLowerCase();
    return lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".webp");
  }

  function isTextLikePath(path) {
    var lower = String(path || "").toLowerCase();
    return (
      lower.endsWith(".json") ||
      lower.endsWith(".lang") ||
      lower.endsWith(".js") ||
      lower.endsWith(".mjs") ||
      lower.endsWith(".ts") ||
      lower.endsWith(".txt") ||
      lower.endsWith(".mcfunction") ||
      lower.endsWith(".material")
    );
  }

  /**
   * Discovers all Bedrock sub-packs (BP / RP / SKIN_PACK / WORLD_TEMPLATE) inside a ZIP buffer,
   * supporting root manifest, wrapped single folders, multi-folder .mcaddon, and nested .mcpack archives.
   */
  async function extractSubpacksFromBuffer(arrayBuffer, packDescriptor, packIndex) {
    if (!JSZipRef) throw new Error("JSZip library is not loaded.");
    var rootZip = await JSZipRef.loadAsync(arrayBuffer);
    var discovered = [];
    var warnings = [];
    var totalUncompressed = 0;

    async function inspectZipInstance(zipObj, prefixHint) {
      var manifestPaths = [];
      var nestedArchivePaths = [];

      zipObj.forEach(function (relPath, entry) {
        if (entry.dir) return;
        var norm = normalizePath(relPath);
        if (isIgnoredZipEntry(norm)) return;
        var lower = norm.toLowerCase();
        if (lower === "manifest.json" || lower.endsWith("/manifest.json")) {
          manifestPaths.push(norm);
        } else if (lower.endsWith(".mcpack") || lower.endsWith(".zip")) {
          nestedArchivePaths.push(norm);
        }
      });

      // Unpack nested .mcpack / .zip files found inside .mcaddon archives
      for (var n = 0; n < nestedArchivePaths.length; n++) {
        var nestedPath = nestedArchivePaths[n];
        try {
          var nestedBuf = await zipObj.file(nestedPath).async("uint8array");
          var nestedZip = await JSZipRef.loadAsync(nestedBuf);
          await inspectZipInstance(nestedZip, prefixHint + "/" + nestedPath);
        } catch (err) {
          warnings.push("Skipped unreadable nested archive '" + nestedPath + "': " + (err && err.message ? err.message : "corrupt zip"));
        }
      }

      if (manifestPaths.length === 0) {
        return;
      }

      // Sort shortest first so outer manifests are discovered before subpack manifests
      manifestPaths.sort(function (a, b) {
        return a.length - b.length;
      });

      // Exclude manifest.json inside subpacks/<tier>/ folders that belong to an owning root pack
      var owningRoots = [];
      for (var m = 0; m < manifestPaths.length; m++) {
        var mp = manifestPaths[m];
        var rootDir = mp === "manifest.json" ? "" : mp.slice(0, mp.length - "manifest.json".length);
        var isSubpackManifest = owningRoots.some(function (owner) {
          return (
            mp.toLowerCase().indexOf((owner + "subpacks/").toLowerCase()) === 0
          );
        });
        if (!isSubpackManifest) {
          owningRoots.push(rootDir);
        }
      }

      for (var r = 0; r < owningRoots.length; r++) {
        var subRoot = owningRoots[r];
        var manifestFullPath = subRoot + "manifest.json";
        var manifestEntry = zipObj.file(manifestFullPath);
        if (!manifestEntry) continue;
        var manifestText = await manifestEntry.async("string");
        var parsedManifest = tryParseJsonc(manifestText);
        if (!parsedManifest.ok || !parsedManifest.value) {
          warnings.push("Invalid manifest.json in '" + packDescriptor.name + "' (" + manifestFullPath + "): " + parsedManifest.error);
          continue;
        }
        var manifestJson = parsedManifest.value;
        var subType = classifySubpackFromManifest(manifestJson);
        if (subType === "WORLD_TEMPLATE") {
          warnings.push("'" + packDescriptor.name + "' contains a World Template (" + manifestFullPath + ") which cannot be converted into an addon.");
          continue;
        }

        var files = new Map();
        var promises = [];
        zipObj.forEach(function (entryPath, zipEntry) {
          if (zipEntry.dir) return;
          var norm = normalizePath(entryPath);
          if (isIgnoredZipEntry(norm)) return;
          if (subRoot && norm.indexOf(subRoot) !== 0) return;
          var rel = subRoot ? norm.slice(subRoot.length) : norm;
          if (!rel) return;
          // Ignore nested archives already processed
          var relLower = rel.toLowerCase();
          if (relLower.endsWith(".mcpack") || relLower.endsWith(".zip")) return;

          promises.push(
            zipEntry.async("uint8array").then(function (bytes) {
              totalUncompressed += bytes.length;
              files.set(rel, {
                relPath: rel,
                lowerPath: rel.toLowerCase(),
                bytes: bytes,
                size: bytes.length,
                crc32: computeCrc32(bytes),
                textCache: null
              });
            })
          );
        });
        await Promise.all(promises);

        var iconDataUri = null;
        var iconEntry = files.get("pack_icon.png") || findCaseInsensitiveFile(files, "pack_icon.png");
        if (iconEntry && iconEntry.bytes.length <= 512 * 1024) {
          iconDataUri = "data:image/png;base64," + uint8ToBase64(iconEntry.bytes);
        }

        var header = manifestJson.header || {};
        var minEngine = normalizeVersionTuple(header.min_engine_version || [1, 20, 80]);
        var deps = Array.isArray(manifestJson.dependencies) ? manifestJson.dependencies : [];
        var scriptDeps = [];
        for (var d = 0; d < deps.length; d++) {
          var dep = deps[d];
          if (dep && typeof dep.module_name === "string" && dep.module_name.indexOf("@minecraft/") === 0) {
            scriptDeps.push({
              moduleName: dep.module_name,
              version: String(dep.version || "1.0.0")
            });
          }
        }
        var scriptEntry = null;
        if (Array.isArray(manifestJson.modules)) {
          for (var modIdx = 0; modIdx < manifestJson.modules.length; modIdx++) {
            var mod = manifestJson.modules[modIdx];
            if (mod && (mod.type === "script" || mod.type === "javascript") && mod.entry) {
              scriptEntry = normalizePath(mod.entry);
            }
          }
        }

        var subSeq = discovered.length;
        var baseSlug = sanitizePackSlug(packDescriptor.name, packIndex);
        var baseNsPrefix = sanitizeNamespacePrefix(packDescriptor.name, packIndex);
        discovered.push({
          packIndex: packIndex,
          packName: packDescriptor.name,
          slug: subSeq > 0 ? (baseSlug + "_s" + (subSeq + 1)) : baseSlug,
          nsPrefix: subSeq > 0 ? (baseNsPrefix + "s" + (subSeq + 1)) : baseNsPrefix,
          subpackId: sanitizePackSlug(header.name || packDescriptor.name, packIndex) + "_" + (subSeq + 1),
          type: subType === "SKIN_PACK" ? "RP" : subType,
          originalRole: subType,
          manifest: manifestJson,
          manifestSanitized: parsedManifest.wasSanitized,
          headerName: String(header.name || packDescriptor.name || "Merged Pack"),
          headerUuid: String(header.uuid || ""),
          minEngineVersion: minEngine,
          capabilities: Array.isArray(manifestJson.capabilities) ? manifestJson.capabilities.slice() : [],
          scriptEntry: scriptEntry,
          scriptDeps: scriptDeps,
          iconDataUri: iconDataUri,
          files: files
        });
      }
    }

    await inspectZipInstance(rootZip, packDescriptor.name);

    return {
      subpacks: discovered,
      warnings: warnings,
      uncompressedBytes: totalUncompressed
    };
  }

  function findCaseInsensitiveFile(filesMap, targetPath) {
    var targetLower = normalizePath(targetPath).toLowerCase();
    var found = null;
    filesMap.forEach(function (fileObj) {
      if (!found && fileObj.lowerPath === targetLower) {
        found = fileObj;
      }
    });
    return found;
  }

  function decodeFileText(fileObj) {
    if (fileObj.textCache !== null) return fileObj.textCache;
    var text = typeof TextDecoder === "function"
      ? new TextDecoder("utf-8").decode(fileObj.bytes)
      : Buffer.from(fileObj.bytes).toString("utf8");
    fileObj.textCache = text;
    return text;
  }

  function encodeTextUtf8(str) {
    if (typeof TextEncoder === "function") {
      return new TextEncoder().encode(str);
    }
    return new Uint8Array(Buffer.from(str, "utf8"));
  }

  function extractBedrockIdentifier(jsonObj, relPath) {
    if (!jsonObj || typeof jsonObj !== "object") return null;
    var lower = relPath.toLowerCase();
    if (lower.indexOf("entities/") === 0 && jsonObj["minecraft:entity"] && jsonObj["minecraft:entity"].description) {
      return { kind: "entity", id: jsonObj["minecraft:entity"].description.identifier || null };
    }
    if (lower.indexOf("blocks/") === 0 && jsonObj["minecraft:block"] && jsonObj["minecraft:block"].description) {
      return { kind: "block", id: jsonObj["minecraft:block"].description.identifier || null };
    }
    if (lower.indexOf("items/") === 0 && jsonObj["minecraft:item"] && jsonObj["minecraft:item"].description) {
      return { kind: "item", id: jsonObj["minecraft:item"].description.identifier || null };
    }
    if (lower.indexOf("attachables/") === 0 && jsonObj["minecraft:attachable"] && jsonObj["minecraft:attachable"].description) {
      return { kind: "attachable", id: jsonObj["minecraft:attachable"].description.identifier || null };
    }
    if (lower.indexOf("spawn_rules/") === 0 && jsonObj["minecraft:spawn_rules"] && jsonObj["minecraft:spawn_rules"].description) {
      return { kind: "spawn_rule", id: jsonObj["minecraft:spawn_rules"].description.identifier || null };
    }
    if (lower.indexOf("recipes/") === 0) {
      var recipeKeys = ["minecraft:recipe_shaped", "minecraft:recipe_shapeless", "minecraft:recipe_furnace", "minecraft:recipe_brewing_mix", "minecraft:recipe_smithing_transform"];
      for (var i = 0; i < recipeKeys.length; i++) {
        var rNode = jsonObj[recipeKeys[i]];
        if (rNode && rNode.description && rNode.description.identifier) {
          return { kind: "recipe", id: rNode.description.identifier };
        }
      }
    }
    return null;
  }

  function isVanillaOverridePath(lowerPath) {
    return (
      lowerPath === "entities/player.json" ||
      lowerPath === "entity/player.entity.json" ||
      lowerPath === "attachables/player.json"
    );
  }

  function extractScriptImports(jsCode) {
    var specs = [];
    var re = /(?:import\s+(?:[\s\S]*?\s+from\s+)?|export\s+(?:[\s\S]*?\s+from\s+)|import\s*\()\s*["']([^"']+)["']/g;
    var match;
    while ((match = re.exec(jsCode)) !== null) {
      specs.push(match[1]);
    }
    return specs;
  }

  function detectLegacyScriptPatterns(jsCode) {
    var warnings = [];
    if (/["']mojang-minecraft(?:-ui)?["']/.test(jsCode)) {
      warnings.push("Uses legacy 'mojang-minecraft' import (auto-upgraded to '@minecraft/server').");
    }
    if (/\bworld\.events\b/.test(jsCode)) {
      warnings.push("Uses legacy 'world.events' (removed in newer @minecraft/server 1.x+/2.x; auto-patched to world.afterEvents / world.beforeEvents).");
    }
    if (/\.runCommand\s*\(/.test(jsCode)) {
      warnings.push("Uses '.runCommand()' which is restricted in read-only beforeEvents or newer API versions.");
    }
    return warnings;
  }

  function modernizeLegacyScriptCode(jsCode) {
    var src = String(jsCode || "");
    var next = src;
    next = next.replace(/(from\s*|import\s*\(\s*)(["'])mojang-minecraft\2/g, "$1$2@minecraft/server$2");
    next = next.replace(/(from\s*|import\s*\(\s*)(["'])mojang-minecraft-ui\2/g, "$1$2@minecraft/server-ui$2");
    next = next.replace(/\bworld\.events\.beforeChat\b/g, "world.beforeEvents.chatSend");
    next = next.replace(/\bworld\.events\.chat\b/g, "world.afterEvents.chatSend");
    next = next.replace(
      /\bworld\.events\.(entitySpawn|entityDie|entityHurt|entityHitEntity|itemUse|playerJoin|playerSpawn|playerLeave|blockBreak|blockPlace|playerBreakBlock|playerPlaceBlock)\b/g,
      "world.afterEvents.$1"
    );
    return { code: next, changed: next !== src };
  }

  function defaultVersionForMinecraftModule(modName) {
    var map = {
      "@minecraft/server": "1.11.0",
      "@minecraft/server-ui": "1.3.0",
      "@minecraft/server-gametest": "1.0.0-beta",
      "@minecraft/server-net": "1.0.0-beta",
      "@minecraft/server-admin": "1.0.0-beta",
      "@minecraft/debug-utilities": "1.0.0-beta"
    };
    return map[modName] || "1.0.0-beta";
  }

  function repairSoundDefinitionsPaths(soundDefsObj) {
    if (!soundDefsObj || !soundDefsObj.sound_definitions || typeof soundDefsObj.sound_definitions !== "object") {
      return { value: soundDefsObj, repairedCount: 0 };
    }
    var repairedCount = 0;
    var nextDefs = {};
    var defs = soundDefsObj.sound_definitions;
    Object.keys(defs).forEach(function (k) {
      var entry = defs[k];
      if (!entry || typeof entry !== "object" || !Array.isArray(entry.sounds)) {
        nextDefs[k] = entry;
        return;
      }
      var entryChanged = false;
      var nextSounds = entry.sounds.map(function (s) {
        if (typeof s === "string") {
          var cleaned = s.replace(/\\/g, "/").replace(/\.(ogg|wav|fsb)$/i, "");
          if (cleaned !== s) {
            repairedCount++;
            entryChanged = true;
          }
          return cleaned;
        }
        if (s && typeof s === "object" && typeof s.name === "string") {
          var cleanedName = s.name.replace(/\\/g, "/").replace(/\.(ogg|wav|fsb)$/i, "");
          if (cleanedName !== s.name) {
            repairedCount++;
            entryChanged = true;
            return Object.assign({}, s, { name: cleanedName });
          }
        }
        return s;
      });
      nextDefs[k] = entryChanged ? Object.assign({}, entry, { sounds: nextSounds }) : entry;
    });
    if (repairedCount === 0) return { value: soundDefsObj, repairedCount: 0 };
    return {
      value: Object.assign({}, soundDefsObj, { sound_definitions: nextDefs }),
      repairedCount: repairedCount
    };
  }

  function stripJsComments(code) {
    var src = String(code || "");
    var out = [];
    var inStr = false;
    var quote = "";
    var escaped = false;
    for (var i = 0; i < src.length; i++) {
      var ch = src[i];
      var next = i + 1 < src.length ? src[i + 1] : "";
      if (inStr) {
        out.push(ch);
        if (escaped) {
          escaped = false;
        } else if (ch === "\\") {
          escaped = true;
        } else if (ch === quote) {
          inStr = false;
        }
        continue;
      }
      if (ch === "\"" || ch === "'" || ch === "`") {
        inStr = true;
        quote = ch;
        out.push(ch);
      } else if (ch === "/" && next === "/") {
        i += 2;
        while (i < src.length && src[i] !== "\n") i++;
        if (i < src.length) out.push("\n");
      } else if (ch === "/" && next === "*") {
        i += 2;
        while (i < src.length - 1 && !(src[i] === "*" && src[i + 1] === "/")) i++;
        i++;
      } else {
        out.push(ch);
      }
    }
    return out.join("");
  }

  function classifyScriptFile(jsCode, relPath, customNsSet) {
    var clean = stripJsComments(jsCode);
    var lowerCode = clean.toLowerCase();

    // Detect whether code targets or spawns non-player mobs around the player
    var hasMobWorldTargeting = (
      /\bspawnEntity\s*\(/.test(clean) ||
      /\bafterEvents\.entitySpawn\b/.test(clean) ||
      /\bbeforeEvents\.entitySpawn\b/.test(clean) ||
      /\bafterEvents\.entityDie\b/.test(clean) ||
      /\bafterEvents\.entityHurt\b/.test(clean) ||
      /\bafterEvents\.entityHitEntity\b/.test(clean) ||
      /\bgetEntitiesFromRay\s*\(/.test(clean) ||
      /\bgetEntitiesAtBlockLocation\s*\(/.test(clean) ||
      /\bgetEntitiesFromViewDirection\s*\(/.test(clean) ||
      /\bcreateExplosion\s*\(/.test(clean) ||
      /families\s*:\s*\[[^\]]*monster/i.test(clean)
    );

    if (!hasMobWorldTargeting) {
      var geRe = /\bgetEntities\s*\(([^)]{0,200})\)/g;
      var geMatch;
      while ((geMatch = geRe.exec(clean)) !== null) {
        var argsText = String(geMatch[1] || "");
        var targetsOnlyPlayerType = /\btype\s*:\s*["'](?:minecraft:)?player["']/i.test(argsText);
        var targetsOnlyPlayerFamily = /\bfamilies\s*:\s*\[\s*["']player["']\s*\]/i.test(argsText);
        if (!targetsOnlyPlayerType && !targetsOnlyPlayerFamily) {
          hasMobWorldTargeting = true;
          break;
        }
      }
    }

    var hasPlayerMovementAction = (
      /\bplayAnimation\s*\(/.test(clean) ||
      /\bapplyImpulse\s*\(/.test(clean) ||
      /\bapplyKnockback\s*\(/.test(clean) ||
      /\bclearVelocity\s*\(/.test(clean) ||
      /\bgetVelocity\s*\(/.test(clean) ||
      /\bteleport\s*\(/.test(clean) ||
      /\binputPermissions\b/.test(clean) ||
      /\bcamera\.(setCamera|fade|clear)\b/.test(clean) ||
      /\bisSprinting\b/.test(clean) ||
      /\bisSneaking\b/.test(clean) ||
      /\bisJumping\b/.test(clean) ||
      /\bisGliding\b/.test(clean) ||
      /\bplayanimation\b/i.test(clean)
    );

    var targetsPlayers = (
      /\bgetPlayers\s*\(/.test(clean) ||
      /\bgetAllPlayers\s*\(/.test(clean) ||
      /\bplayer\./i.test(clean) ||
      /\bsource\./.test(clean) ||
      /\bafterEvents\.itemUse\b/.test(clean) ||
      /\bbeforeEvents\.itemUse\b/.test(clean) ||
      /\bafterEvents\.playerSwing\b/.test(clean) ||
      /\bafterEvents\.buttonPush\b/.test(clean) ||
      /\btype\s*:\s*["'](?:minecraft:)?player["']/i.test(clean) ||
      /\bfamilies\s*:\s*\[\s*["']player["']\s*\]/i.test(clean)
    );

    var hasCustomNsRef = false;
    if (customNsSet && customNsSet.size > 0) {
      customNsSet.forEach(function (ns) {
        if (lowerCode.indexOf(ns + ":") >= 0) {
          hasCustomNsRef = true;
        }
      });
    }

    var hasEventOrLoop = (
      /\bafterEvents\./.test(clean) ||
      /\bbeforeEvents\./.test(clean) ||
      /\brunInterval\s*\(/.test(clean) ||
      /\brunTimeout\s*\(/.test(clean) ||
      /\bsystem\.run\s*\(/.test(clean)
    );

    if (hasPlayerMovementAction && targetsPlayers && !hasMobWorldTargeting) {
      return "PLAYER_ABILITY_SCRIPT";
    }
    if (hasCustomNsRef && !hasMobWorldTargeting && !hasPlayerMovementAction &&
        (/\bafterEvents\.(itemUse|itemStartUse|itemCompleteUse|playerInteractWithBlock|playerInteractWithEntity)\b/.test(clean) ||
         /\bbeforeEvents\.(itemUse|playerInteractWithBlock)\b/.test(clean) ||
         /\bitemComponentRegistry\b/.test(clean) ||
         /\bblockComponentRegistry\b/.test(clean))) {
      return "OBJECT_ONLY_SCRIPT";
    }
    if (!hasEventOrLoop && (/\bexport\s+(function|const|let|var|class|default|\{)/.test(clean) ||
        (!hasMobWorldTargeting && !hasPlayerMovementAction && !hasCustomNsRef && /\bimport\s+(?:[\s\S]*?\s+from\s+)?["']\./.test(clean)))) {
      return "SHARED_HELPER";
    }
    if (hasMobWorldTargeting || hasEventOrLoop || /\bscoreboard\b/.test(clean)) {
      return "SCRIPT";
    }
    if (hasCustomNsRef) {
      return "OBJECT_ONLY_SCRIPT";
    }
    return "SCRIPT";
  }

  function resolveRelativeScriptPath(fromRelPath, importSpec) {
    if (!importSpec || importSpec.indexOf(".") !== 0) return null;
    var fromParts = normalizePath(fromRelPath).split("/");
    fromParts.pop(); // drop filename
    var specParts = normalizePath(importSpec).split("/");
    for (var i = 0; i < specParts.length; i++) {
      var seg = specParts[i];
      if (!seg || seg === ".") continue;
      if (seg === "..") {
        if (fromParts.length > 0) fromParts.pop();
      } else {
        fromParts.push(seg);
      }
    }
    var joined = fromParts.join("/");
    if (!/\.(js|mjs)$/i.test(joined)) joined += ".js";
    return joined.toLowerCase();
  }

  function isBasePlayerMovementAnimKey(shortKey, animRef, customNsSet) {
    var k = String(shortKey || "").toLowerCase();
    var ref = String(animRef || "").toLowerCase();
    if (customNsSet && customNsSet.size > 0) {
      var hitsCustom = false;
      customNsSet.forEach(function (ns) {
        if (
          k.indexOf(ns + "_") === 0 ||
          k.indexOf(ns + ".") === 0 ||
          ref.indexOf("." + ns + ".") >= 0 ||
          ref.indexOf("." + ns + "_") >= 0
        ) {
          hitsCustom = true;
        }
      });
      if (hitsCustom) return false;
    }
    if (BASE_PLAYER_MOVEMENT_ANIM_RE.test(k)) return true;
    if (/^(animation|controller\.animation)\.(player|humanoid)\./i.test(ref) && BASE_PLAYER_MOVEMENT_ANIM_RE.test(ref)) {
      return true;
    }
    if (/^variable\./.test(k) || k === "enable_attachables" || k === "default") return true;
    return false;
  }

  function isVanillaSoundPath(lowerPath) {
    for (var i = 0; i < VANILLA_SOUND_PATH_PREFIXES.length; i++) {
      if (lowerPath.indexOf(VANILLA_SOUND_PATH_PREFIXES[i]) === 0) return true;
    }
    return lowerPath === "sounds/music_definitions.json";
  }

  function isVanillaSoundKey(soundKey) {
    var lower = String(soundKey || "").toLowerCase().trim();
    if (!lower) return false;
    if (lower.indexOf("minecraft:") === 0) return true;
    for (var i = 0; i < VANILLA_SOUND_KEY_PREFIXES.length; i++) {
      if (lower.indexOf(VANILLA_SOUND_KEY_PREFIXES[i]) === 0) return true;
    }
    return false;
  }

  function collectPackCustomContext(subpacks) {
    var customNamespaces = new Set();
    var customNamespacesByPack = new Map();
    var customAssetRefsByPack = new Map();
    var customAnimIdsByPack = new Map(); // packIndex -> Set<string> (animation.*, controller.animation.*, geometry.*)
    var soundDefsEntries = []; // { packIndex, defs }
    var atlasEntries = [];     // { packIndex, textureData }

    var ASSET_FIELD_KEYS = new Set([
      "texture", "textures", "icon", "minecraft:icon", "geometry",
      "default", "up", "down", "north", "south", "east", "west", "side", "carried",
      "sound", "sound_effect", "sound_event", "sound_name",
      "ambient", "ambient_sound_event", "ambient_sound_event_name",
      "use_sound", "open_sound", "close_sound", "hurt_sound", "death_sound",
      "step_sound", "play_sound", "stop_sound", "spawn_sound", "cast_sound",
      "hit_sound", "attack_sound", "charge_sound", "equip_sound",
      "shoot_sound", "impact_sound", "loop_sound", "idle_sound", "path"
    ]);

    function addPackAnimId(packIdx, idVal) {
      if (typeof idVal !== "string") return;
      var lower = idVal.trim().toLowerCase();
      if (!lower || lower.length < 4) return;
      if (!customAnimIdsByPack.has(packIdx)) customAnimIdsByPack.set(packIdx, new Set());
      customAnimIdsByPack.get(packIdx).add(lower);
    }

    function collectClientEntityAnimIds(packIdx, desc) {
      if (!desc || typeof desc !== "object") return;
      ["animations", "animation_controllers", "render_controllers", "geometry"].forEach(function (field) {
        var bucket = desc[field];
        if (!bucket) return;
        if (typeof bucket === "string") {
          addPackAnimId(packIdx, bucket);
        } else if (Array.isArray(bucket)) {
          for (var bi = 0; bi < bucket.length; bi++) {
            var item = bucket[bi];
            if (typeof item === "string") addPackAnimId(packIdx, item);
            else if (item && typeof item === "object") {
              Object.keys(item).forEach(function (k) { addPackAnimId(packIdx, k); });
            }
          }
        } else if (typeof bucket === "object") {
          Object.keys(bucket).forEach(function (k) {
            if (typeof bucket[k] === "string") addPackAnimId(packIdx, bucket[k]);
          });
        }
      });
    }

    function addPackAssetRef(packIdx, strVal) {
      if (typeof strVal !== "string") return;
      var trimmed = strVal.trim();
      if (!trimmed || trimmed.indexOf("minecraft:") === 0) return;
      var norm = normalizePath(trimmed).replace(/\.(png|tga|jpg|jpeg|wav|ogg|fsb|json)$/i, "").toLowerCase();
      if (!norm || norm.length < 3) return;
      if (!customAssetRefsByPack.has(packIdx)) customAssetRefsByPack.set(packIdx, new Set());
      customAssetRefsByPack.get(packIdx).add(norm);
    }

    function addPackSoundRef(packIdx, sndKey) {
      if (typeof sndKey !== "string") return;
      var trimmed = sndKey.trim().toLowerCase();
      if (!trimmed || trimmed.length < 3 || isVanillaSoundKey(trimmed)) return;
      if (!customAssetRefsByPack.has(packIdx)) customAssetRefsByPack.set(packIdx, new Set());
      customAssetRefsByPack.get(packIdx).add(trimmed);
    }

    var SOUND_EVENT_KEYS = new Set([
      "sound", "sound_effect", "sound_event", "sound_name",
      "ambient", "ambient_sound_event", "ambient_sound_event_name",
      "use_sound", "open_sound", "close_sound", "hurt_sound", "death_sound",
      "step_sound", "play_sound", "stop_sound", "spawn_sound", "cast_sound",
      "hit_sound", "attack_sound", "charge_sound", "equip_sound",
      "shoot_sound", "impact_sound", "loop_sound", "idle_sound"
    ]);

    function collectAssetRefs(packIdx, node, parentKey) {
      if (typeof node === "string") {
        var pk = String(parentKey || "").toLowerCase();
        if (SOUND_EVENT_KEYS.has(pk) && node.indexOf("sounds/") !== 0 && node.indexOf("textures/") !== 0) {
          addPackSoundRef(packIdx, node);
        } else if (ASSET_FIELD_KEYS.has(pk) || node.indexOf("textures/") === 0 || node.indexOf("sounds/") === 0 ||
            node.indexOf("animations/") === 0 || node.indexOf("models/") === 0) {
          addPackAssetRef(packIdx, node);
        }
        return;
      }
      if (Array.isArray(node)) {
        for (var i = 0; i < node.length; i++) collectAssetRefs(packIdx, node[i], parentKey);
      } else if (node && typeof node === "object") {
        var keys = Object.keys(node);
        for (var k = 0; k < keys.length; k++) {
          collectAssetRefs(packIdx, node[keys[k]], keys[k]);
        }
      }
    }

    function collectSoundJsonRefs(packIdx, node) {
      if (typeof node === "string") {
        if (node.indexOf("sounds/") === 0) {
          addPackAssetRef(packIdx, node);
        } else {
          addPackSoundRef(packIdx, node);
        }
        return;
      }
      if (Array.isArray(node)) {
        for (var i = 0; i < node.length; i++) collectSoundJsonRefs(packIdx, node[i]);
      } else if (node && typeof node === "object") {
        var keys = Object.keys(node);
        for (var k = 0; k < keys.length; k++) {
          var ck = keys[k];
          if (ck === "base" || ck === "volume" || ck === "pitch") continue;
          if (ck === "sound" || ck === "events" || typeof node[ck] === "string" || typeof node[ck] === "object") {
            collectSoundJsonRefs(packIdx, node[ck]);
          }
        }
      }
    }

    // Pass 1: collect custom namespaces & direct object/script/mcfunction references
    for (var s = 0; s < subpacks.length; s++) {
      var sp = subpacks[s];
      if (!customNamespacesByPack.has(sp.packIndex)) customNamespacesByPack.set(sp.packIndex, new Set());
      var nsSet = customNamespacesByPack.get(sp.packIndex);
      sp.files.forEach(function (fileObj) {
        var lp = fileObj.lowerPath;
        if (lp.indexOf("scripts/") === 0 && (lp.endsWith(".js") || lp.endsWith(".mjs"))) {
          var jsText = decodeFileText(fileObj);
          var jsPlayRe = /\bplaySound\s*\(\s*["']([^"']+)["']/g;
          var jsMatch;
          while ((jsMatch = jsPlayRe.exec(jsText)) !== null) {
            addPackSoundRef(sp.packIndex, jsMatch[1]);
          }
          return;
        }
        if (lp.indexOf("functions/") === 0 && lp.endsWith(".mcfunction")) {
          var fnText = decodeFileText(fileObj);
          var fnPlayRe = /^\s*(?:\/)?playsound\s+([^\s]+)/gim;
          var fnMatch;
          while ((fnMatch = fnPlayRe.exec(fnText)) !== null) {
            addPackSoundRef(sp.packIndex, fnMatch[1]);
          }
          return;
        }
        if (!lp.endsWith(".json")) return;
        var parsed = tryParseJsonc(decodeFileText(fileObj));
        if (!parsed.ok || !parsed.value || typeof parsed.value !== "object") return;

        if (lp === "sounds/sound_definitions.json" && parsed.value.sound_definitions && typeof parsed.value.sound_definitions === "object") {
          soundDefsEntries.push({ packIndex: sp.packIndex, defs: parsed.value.sound_definitions });
          return;
        }
        if ((lp === "textures/item_texture.json" || lp === "textures/terrain_texture.json") &&
            parsed.value.texture_data && typeof parsed.value.texture_data === "object") {
          atlasEntries.push({ packIndex: sp.packIndex, textureData: parsed.value.texture_data });
          return;
        }
        if (lp === "sounds.json") {
          var entitySounds = parsed.value.entity_sounds && parsed.value.entity_sounds.entities;
          if (entitySounds && typeof entitySounds === "object") {
            Object.keys(entitySounds).forEach(function (entKey) {
              if (entKey.indexOf(":") > 0 && entKey.indexOf("minecraft:") !== 0) {
                var ens = entKey.split(":")[0].toLowerCase();
                customNamespaces.add(ens);
                nsSet.add(ens);
                collectSoundJsonRefs(sp.packIndex, entitySounds[entKey]);
              }
            });
          }
          var blockSounds = parsed.value.block_sounds;
          if (blockSounds && typeof blockSounds === "object") {
            Object.keys(blockSounds).forEach(function (blkKey) {
              if (blkKey.indexOf(":") > 0 && blkKey.indexOf("minecraft:") !== 0) {
                var bns = blkKey.split(":")[0].toLowerCase();
                customNamespaces.add(bns);
                nsSet.add(bns);
                collectSoundJsonRefs(sp.packIndex, blockSounds[blkKey]);
              }
            });
          }
          var interSounds = parsed.value.interactive_sounds && parsed.value.interactive_sounds.block_sounds;
          if (interSounds && typeof interSounds === "object") {
            Object.keys(interSounds).forEach(function (iblkKey) {
              if (iblkKey.indexOf(":") > 0 && iblkKey.indexOf("minecraft:") !== 0) {
                var ibns = iblkKey.split(":")[0].toLowerCase();
                customNamespaces.add(ibns);
                nsSet.add(ibns);
                collectSoundJsonRefs(sp.packIndex, interSounds[iblkKey]);
              }
            });
          }
          return;
        }

        var ext = isVanillaOverridePath(lp) ? null : extractBedrockIdentifier(parsed.value, fileObj.relPath);
        if (ext && ext.id && ext.id.indexOf(":") > 0) {
          var ns = ext.id.split(":")[0].toLowerCase();
          if (ns !== "minecraft") {
            customNamespaces.add(ns);
            nsSet.add(ns);
            collectAssetRefs(sp.packIndex, parsed.value, "");
          }
        }
        // Also inspect RP client entity / attachable for custom namespaces & animation/geometry IDs
        var clientEnt = parsed.value["minecraft:client_entity"] || parsed.value["minecraft:attachable"];
        if (clientEnt && clientEnt.description && typeof clientEnt.description.identifier === "string") {
          var cid = clientEnt.description.identifier;
          var cns = cid.indexOf(":") > 0 ? cid.split(":")[0].toLowerCase() : "";
          if (cns && cns !== "minecraft") {
            customNamespaces.add(cns);
            nsSet.add(cns);
            collectAssetRefs(sp.packIndex, clientEnt.description, "");
            collectClientEntityAnimIds(sp.packIndex, clientEnt.description);
          }
        }
      });
    }

    // Pass 2a: link custom/mod-scoped sound_definitions.json keys to their audio file paths
    for (var sdIdx = 0; sdIdx < soundDefsEntries.length; sdIdx++) {
      var sdPackIdx = soundDefsEntries[sdIdx].packIndex;
      var sdDefs = soundDefsEntries[sdIdx].defs;
      var sdNsSet = customNamespacesByPack.get(sdPackIdx);
      var sdRefSet = customAssetRefsByPack.get(sdPackIdx);
      Object.keys(sdDefs).forEach(function (sdKey) {
        var sdEntry = sdDefs[sdKey];
        if (!sdEntry || typeof sdEntry !== "object" || !Array.isArray(sdEntry.sounds)) return;
        var isOwned = !isVanillaSoundKey(sdKey) || isKeyCustomModScoped(sdKey, sdEntry, sdNsSet, sdRefSet);
        if (!isOwned) return;
        for (var si = 0; si < sdEntry.sounds.length; si++) {
          var sItem = sdEntry.sounds[si];
          var sPath = typeof sItem === "string" ? sItem : (sItem && typeof sItem.name === "string" ? sItem.name : "");
          if (!sPath) continue;
          var normAudio = normalizePath(sPath).replace(/\.(wav|ogg|fsb)$/i, "").toLowerCase();
          if (normAudio && !isVanillaSoundPath(normAudio + ".ogg")) {
            addPackAssetRef(sdPackIdx, normAudio);
          }
        }
      });
    }

    // Pass 2b: link custom/mod-scoped item_texture.json & terrain_texture.json entries to their PNG/TGA paths
    for (var atIdx = 0; atIdx < atlasEntries.length; atIdx++) {
      var atPackIdx = atlasEntries[atIdx].packIndex;
      var atData = atlasEntries[atIdx].textureData;
      var atNsSet = customNamespacesByPack.get(atPackIdx);
      var atRefSet = customAssetRefsByPack.get(atPackIdx);
      Object.keys(atData).forEach(function (shortName) {
        var entry = atData[shortName];
        if (!isKeyCustomModScoped(shortName, entry, atNsSet, atRefSet)) return;
        var tList = [];
        if (entry && typeof entry.textures === "string") tList.push(entry.textures);
        else if (entry && Array.isArray(entry.textures)) {
          for (var ati = 0; ati < entry.textures.length; ati++) {
            var tiObj = entry.textures[ati];
            if (typeof tiObj === "string") tList.push(tiObj);
            else if (tiObj && typeof tiObj.path === "string") tList.push(tiObj.path);
          }
        }
        for (var tli = 0; tli < tList.length; tli++) {
          addPackAssetRef(atPackIdx, tList[tli]);
        }
      });
    }

    return {
      customNamespaces: customNamespaces,
      customNamespacesByPack: customNamespacesByPack,
      customAssetRefsByPack: customAssetRefsByPack,
      customAnimIdsByPack: customAnimIdsByPack
    };
  }

  function isCustomModAssetPath(subpack, fileObj, packContext) {
    var lp = fileObj.lowerPath;
    if (lp.indexOf("textures/custom/") === 0 || lp.indexOf("sounds/custom/") === 0) {
      return true;
    }
    var nsSet = packContext.customNamespacesByPack.get(subpack.packIndex);
    var refSet = packContext.customAssetRefsByPack.get(subpack.packIndex);
    var noExt = lp.replace(/\.(png|tga|jpg|jpeg|wav|ogg|fsb|json)$/i, "");
    if (refSet && (refSet.has(lp) || refSet.has(noExt))) {
      return true;
    }
    if (nsSet && nsSet.size > 0) {
      var matchedNs = false;
      nsSet.forEach(function (ns) {
        if (lp.indexOf("/" + ns + "/") >= 0 || lp.indexOf("/" + ns + "_") >= 0) {
          matchedNs = true;
        }
      });
      if (matchedNs) return true;
    }
    return false;
  }

  function classifyFileLayer(subpack, fileObj, packContext) {
    var lp = fileObj.lowerPath;
    if (lp.indexOf("scripts/") === 0) return "SCRIPT";
    if (lp.indexOf("ui/") === 0 || lp.indexOf("textures/ui/") === 0 || lp.indexOf("font/") === 0) {
      return "USER_TEXTURE_INTERFACE";
    }

    // Behavior pack content definitions stay in MOD_OBJECTS (custom objects, blocks, items, recipes, catalogs)
    if (
      lp.indexOf("blocks/") === 0 ||
      lp.indexOf("items/") === 0 ||
      lp.indexOf("recipes/") === 0 ||
      lp.indexOf("loot_tables/") === 0 ||
      lp.indexOf("spawn_rules/") === 0 ||
      lp.indexOf("item_catalog/") === 0 ||
      lp.indexOf("features/") === 0 ||
      lp.indexOf("feature_rules/") === 0 ||
      lp.indexOf("biomes/") === 0 ||
      lp.indexOf("functions/") === 0 ||
      lp.indexOf("structures/") === 0 ||
      lp.indexOf("trading/") === 0 ||
      lp.indexOf("dialogue/") === 0 ||
      lp.indexOf("cameras/") === 0 ||
      lp.indexOf("worldgen/") === 0
    ) {
      return "MOD_OBJECTS";
    }

    if (lp.indexOf("entities/") === 0) {
      if (lp === "entities/player.json") {
        // If pack has custom mod objects or scripts, treat BP player.json as mod logic unless pure RP
        var bpNsSet = packContext.customNamespacesByPack.get(subpack.packIndex);
        return ((bpNsSet && bpNsSet.size > 0) || subpack.scriptEntry)
          ? "MOD_OBJECTS"
          : "ANIMATIONS";
      }
      if (fileObj.bytes && lp.endsWith(".json")) {
        var parsedEnt = tryParseJsonc(decodeFileText(fileObj));
        var eid = parsedEnt.ok && parsedEnt.value && parsedEnt.value["minecraft:entity"] && parsedEnt.value["minecraft:entity"].description
          ? String(parsedEnt.value["minecraft:entity"].description.identifier || "")
          : "";
        if (eid && eid.indexOf("minecraft:") !== 0 && eid.indexOf(":") > 0) {
          return "MOD_OBJECTS";
        }
      }
      return "MOD_OBJECTS";
    }

    if (lp.indexOf("sounds/") === 0) {
      if (isCustomModAssetPath(subpack, fileObj, packContext) && !isVanillaSoundPath(lp)) {
        return "MOD_OBJECTS";
      }
      return "SOUNDS";
    }

    if (
      lp.indexOf("animations/") === 0 ||
      lp.indexOf("animation_controllers/") === 0 ||
      lp.indexOf("render_controllers/") === 0 ||
      lp.indexOf("models/") === 0 ||
      lp.indexOf("attachables/") === 0 ||
      lp.indexOf("entity/") === 0
    ) {
      if (isCustomModAssetPath(subpack, fileObj, packContext) && !isVanillaOverridePath(lp)) {
        return "MOD_OBJECTS";
      }
      // Check client entity / attachable identifiers and custom animation/controller/geometry definitions
      if (lp.endsWith(".json")) {
        var parsedClient = tryParseJsonc(decodeFileText(fileObj));
        if (parsedClient.ok && parsedClient.value) {
          var node = parsedClient.value["minecraft:client_entity"] || parsedClient.value["minecraft:attachable"];
          var ident = node && node.description && typeof node.description.identifier === "string"
            ? node.description.identifier
            : "";
          if (ident && ident.indexOf("minecraft:") !== 0 && ident.indexOf(":") > 0) {
            return "MOD_OBJECTS";
          }
          var animIds = packContext.customAnimIdsByPack && packContext.customAnimIdsByPack.get(subpack.packIndex);
          var nsForAnim = packContext.customNamespacesByPack.get(subpack.packIndex);
          var defKeys = [];
          if (parsedClient.value.animations && typeof parsedClient.value.animations === "object") {
            defKeys = defKeys.concat(Object.keys(parsedClient.value.animations));
          }
          if (parsedClient.value.animation_controllers && typeof parsedClient.value.animation_controllers === "object") {
            defKeys = defKeys.concat(Object.keys(parsedClient.value.animation_controllers));
          }
          if (parsedClient.value.render_controllers && typeof parsedClient.value.render_controllers === "object") {
            defKeys = defKeys.concat(Object.keys(parsedClient.value.render_controllers));
          }
          if (Array.isArray(parsedClient.value["minecraft:geometry"])) {
            parsedClient.value["minecraft:geometry"].forEach(function (g) {
              if (g && g.description && typeof g.description.identifier === "string") {
                defKeys.push(g.description.identifier);
              }
            });
          } else if (parsedClient.value["minecraft:geometry"] === undefined) {
            Object.keys(parsedClient.value).forEach(function (gk) {
              if (gk.indexOf("geometry.") === 0) defKeys.push(gk);
            });
          }
          if (defKeys.length > 0 && !isVanillaOverridePath(lp)) {
            var isCustomAnimOwned = defKeys.every(function (dk) {
              var dl = dk.toLowerCase();
              if (animIds && animIds.has(dl)) return true;
              if (nsForAnim && nsForAnim.size > 0) {
                var hitNsAnim = false;
                nsForAnim.forEach(function (ns) {
                  if (dl.indexOf("." + ns + ".") >= 0 || dl.indexOf("." + ns + "_") >= 0 || dl.indexOf("." + ns + ":") >= 0 || dl.indexOf(ns + ":") === 0) {
                    hitNsAnim = true;
                  }
                });
                if (hitNsAnim) return true;
              }
              return false;
            });
            if (isCustomAnimOwned) return "MOD_OBJECTS";
          }
        }
      }
      return "ANIMATIONS";
    }

    if (
      lp.indexOf("fogs/") === 0 ||
      lp.indexOf("lighting/") === 0 ||
      lp.indexOf("atmospherics/") === 0 ||
      lp.indexOf("color_grading/") === 0 ||
      lp.indexOf("water/") === 0 ||
      lp.indexOf("pbr/") === 0 ||
      lp.indexOf("materials/") === 0
    ) {
      return "WORLD_TEXTURES";
    }

    if (lp.indexOf("textures/") === 0) {
      // Custom mod textures inside textures/items/, textures/blocks/, textures/entity/, or textures/custom/
      // stay safely protected under MOD_OBJECTS when referenced by custom objects, atlas entries, or namespaces.
      if (isCustomModAssetPath(subpack, fileObj, packContext)) {
        return "MOD_OBJECTS";
      }
      if (
        lp.indexOf("textures/blocks/") === 0 ||
        lp.indexOf("textures/environment/") === 0 ||
        lp.indexOf("textures/colormap/") === 0 ||
        lp.indexOf("textures/map/") === 0 ||
        lp.indexOf("textures/misc/") === 0
      ) {
        return "WORLD_TEXTURES";
      }
      return "TEXTURES";
    }

    if (lp.indexOf("particles/") === 0) {
      return isCustomModAssetPath(subpack, fileObj, packContext) ? "MOD_OBJECTS" : "TEXTURES";
    }

    return subpack.type === "BP" ? "MOD_OBJECTS" : "TEXTURES";
  }

  function isKeyCustomModScoped(key, entryValue, customNsSet, customRefSet) {
    var kStr = String(key || "").toLowerCase();
    if (kStr.indexOf(":") > 0) {
      var prefix = kStr.split(":")[0];
      if (prefix !== "minecraft") return true;
    }
    if (customNsSet && customNsSet.size > 0) {
      var hitNs = false;
      customNsSet.forEach(function (ns) {
        if (kStr.indexOf(ns + "_") === 0 || kStr.indexOf(ns + ".") === 0 || kStr.indexOf(":" + ns) >= 0) {
          hitNs = true;
        }
      });
      if (hitNs) return true;
    }
    if (customRefSet && customRefSet.has(kStr)) {
      return true;
    }
    if (entryValue && typeof entryValue === "object") {
      var keyIsVanillaSound = isVanillaSoundKey(kStr);
      var stack = [entryValue];
      while (stack.length > 0) {
        var cur = stack.pop();
        if (typeof cur === "string") {
          var normCur = normalizePath(cur).replace(/\.(png|tga|jpg|jpeg|wav|ogg|fsb|json)$/i, "").toLowerCase();
          if (normCur.indexOf("textures/custom/") === 0 || (!keyIsVanillaSound && normCur.indexOf("sounds/custom/") === 0)) {
            return true;
          }
          if (customRefSet && customRefSet.has(normCur)) return true;
          if (customNsSet && customNsSet.size > 0) {
            var matchedNsPath = false;
            customNsSet.forEach(function (ns) {
              if (normCur.indexOf("/" + ns + "/") >= 0 || normCur.indexOf("/" + ns + "_") >= 0) {
                matchedNsPath = true;
              }
            });
            if (matchedNsPath) return true;
          }
        } else if (Array.isArray(cur)) {
          for (var ai = 0; ai < cur.length; ai++) stack.push(cur[ai]);
        } else if (cur && typeof cur === "object") {
          var cKeys = Object.keys(cur);
          for (var ci = 0; ci < cKeys.length; ci++) stack.push(cur[cKeys[ci]]);
        }
      }
    }
    return false;
  }

  function filterRegistryObjectByOptions(lp, parsedObj, subpack, keptOptionsSet, packContext) {
    if (!parsedObj || typeof parsedObj !== "object") return parsedObj;
    var keepWorld = keptOptionsSet.has("WORLD_TEXTURES");
    var keepTex = keptOptionsSet.has("TEXTURES");
    var keepUi = keptOptionsSet.has("USER_TEXTURE_INTERFACE");
    var keepSounds = keptOptionsSet.has("SOUNDS");
    var keepMod = keptOptionsSet.has("MOD_OBJECTS");
    var nsSet = packContext.customNamespacesByPack.get(subpack.packIndex);
    var refSet = packContext.customAssetRefsByPack.get(subpack.packIndex);

    if (lp === "ui/_ui_defs.json" || lp === "ui/_global_variables.json") {
      return keepUi ? parsedObj : null;
    }
    if (lp === "functions/tick.json") {
      return keepMod ? parsedObj : null;
    }
    if (lp === "textures/textures_list.json") {
      return (keepWorld || keepTex || keepMod) ? parsedObj : null;
    }
    if (lp === "biomes_client.json") {
      return keepWorld ? parsedObj : null;
    }
    if (lp === "textures/flipbook_textures.json") {
      if (keepWorld && keepMod) return parsedObj;
      if (!Array.isArray(parsedObj)) return (keepWorld || keepMod) ? parsedObj : null;
      var filteredFb = parsedObj.filter(function (entry) {
        var tile = entry && entry.atlas_tile ? entry.atlas_tile : "";
        var isMod = isKeyCustomModScoped(tile, entry, nsSet, refSet);
        return isMod ? keepMod : keepWorld;
      });
      return filteredFb.length > 0 ? filteredFb : null;
    }
    if (lp === "blocks.json") {
      if (keepWorld && keepMod) return parsedObj;
      if (!keepWorld && !keepMod) return null;
      var outBlocks = {};
      var bCount = 0;
      Object.keys(parsedObj).forEach(function (k) {
        if (k === "format_version") {
          outBlocks[k] = parsedObj[k];
        } else {
          var isMod = isKeyCustomModScoped(k, parsedObj[k], nsSet, refSet);
          if (isMod ? keepMod : keepWorld) {
            outBlocks[k] = parsedObj[k];
            bCount++;
          }
        }
      });
      return bCount > 0 ? outBlocks : null;
    }
    if (lp === "textures/terrain_texture.json") {
      if (keepWorld && keepMod) return parsedObj;
      if ((!keepWorld && !keepMod) || !parsedObj.texture_data) return null;
      var nextTerrain = Object.assign({}, parsedObj, { texture_data: {} });
      var tCount = 0;
      Object.keys(parsedObj.texture_data).forEach(function (k) {
        var isMod = isKeyCustomModScoped(k, parsedObj.texture_data[k], nsSet, refSet);
        if (isMod ? keepMod : keepWorld) {
          nextTerrain.texture_data[k] = parsedObj.texture_data[k];
          tCount++;
        }
      });
      return tCount > 0 ? nextTerrain : null;
    }
    if (lp === "textures/item_texture.json") {
      if (keepTex && keepMod) return parsedObj;
      if ((!keepTex && !keepMod) || !parsedObj.texture_data) return null;
      var nextItem = Object.assign({}, parsedObj, { texture_data: {} });
      var iCount = 0;
      Object.keys(parsedObj.texture_data).forEach(function (k) {
        var isMod = isKeyCustomModScoped(k, parsedObj.texture_data[k], nsSet, refSet);
        if (isMod ? keepMod : keepTex) {
          nextItem.texture_data[k] = parsedObj.texture_data[k];
          iCount++;
        }
      });
      return iCount > 0 ? nextItem : null;
    }
    if (lp === "sounds/sound_definitions.json") {
      if (keepSounds && keepMod) return parsedObj;
      if ((!keepSounds && !keepMod) || !parsedObj.sound_definitions) return null;
      var nextDefs = Object.assign({}, parsedObj, { sound_definitions: {} });
      var sdCount = 0;
      Object.keys(parsedObj.sound_definitions).forEach(function (k) {
        var isMod = !isVanillaSoundKey(k) || isKeyCustomModScoped(k, parsedObj.sound_definitions[k], nsSet, refSet);
        if (isMod ? keepMod : keepSounds) {
          nextDefs.sound_definitions[k] = parsedObj.sound_definitions[k];
          sdCount++;
        }
      });
      return sdCount > 0 ? nextDefs : null;
    }
    if (lp === "sounds.json") {
      if (keepSounds && keepMod) return parsedObj;
      if (!keepSounds && !keepMod) return null;
      var filteredSounds = {};
      var hasCustomSoundSection = false;
      function filterSoundTable(srcTbl) {
        if (!srcTbl || typeof srcTbl !== "object") return null;
        var outTbl = {};
        var cnt = 0;
        Object.keys(srcTbl).forEach(function (k) {
          var isMod = isKeyCustomModScoped(k, srcTbl[k], nsSet, refSet);
          if (isMod ? keepMod : keepSounds) {
            outTbl[k] = srcTbl[k];
            cnt++;
          }
        });
        return cnt > 0 ? outTbl : null;
      }
      if (parsedObj.block_sounds) {
        var bs = filterSoundTable(parsedObj.block_sounds);
        if (bs) { filteredSounds.block_sounds = bs; hasCustomSoundSection = true; }
      }
      if (parsedObj.entity_sounds && parsedObj.entity_sounds.entities) {
        var es = filterSoundTable(parsedObj.entity_sounds.entities);
        if (es) { filteredSounds.entity_sounds = { entities: es }; hasCustomSoundSection = true; }
      }
      if (parsedObj.individual_event_sounds && parsedObj.individual_event_sounds.events) {
        var ies = filterSoundTable(parsedObj.individual_event_sounds.events);
        if (ies) { filteredSounds.individual_event_sounds = { events: ies }; hasCustomSoundSection = true; }
      }
      if (parsedObj.interactive_sounds && parsedObj.interactive_sounds.block_sounds) {
        var isb = filterSoundTable(parsedObj.interactive_sounds.block_sounds);
        if (isb) { filteredSounds.interactive_sounds = { block_sounds: isb }; hasCustomSoundSection = true; }
      }
      return hasCustomSoundSection ? filteredSounds : null;
    }
    return parsedObj;
  }

  function normalizeGroupToken(groupName) {
    var g = String(groupName || "").trim();
    if (!g) return "";
    if (g.indexOf("itemGroup.") === 0) return "minecraft:" + g;
    return g;
  }

  function mergeCraftingCatalogs(slices) {
    if (!slices || slices.length === 0) return null;
    var bestFormat = "1.21.60";
    var categoryMap = new Map(); // catLower -> { category_name, groupsMap: Map<normGroupName, groupObj>, directItems: [] }

    // Merge lowest priority -> highest priority so Priority #1 sets group icon / order cleanly
    for (var s = slices.length - 1; s >= 0; s--) {
      var obj = slices[s];
      if (!obj || typeof obj !== "object") continue;
      if (typeof obj.format_version === "string" && compareVersions(obj.format_version, bestFormat) > 0) {
        bestFormat = obj.format_version;
      }
      var rootCat = obj["minecraft:crafting_items_catalog"];
      if (!rootCat || !Array.isArray(rootCat.categories)) continue;
      for (var ci = 0; ci < rootCat.categories.length; ci++) {
        var cat = rootCat.categories[ci];
        if (!cat || !cat.category_name) continue;
        var catName = String(cat.category_name);
        var catKey = catName.toLowerCase();
        if (!categoryMap.has(catKey)) {
          categoryMap.set(catKey, {
            category_name: catName,
            groupsMap: new Map(),
            directItems: []
          });
        }
        var catBucket = categoryMap.get(catKey);
        if (Array.isArray(cat.items)) {
          for (var di = 0; di < cat.items.length; di++) {
            var dItem = String(cat.items[di]);
            if (catBucket.directItems.indexOf(dItem) < 0) catBucket.directItems.push(dItem);
          }
        }
        if (Array.isArray(cat.groups)) {
          for (var gi = 0; gi < cat.groups.length; gi++) {
            var grp = cat.groups[gi];
            if (!grp) continue;
            var gid = grp.group_identifier || {};
            var rawName = typeof gid === "string" ? gid : String(gid.name || "");
            var normName = normalizeGroupToken(rawName) || ("group_" + gi);
            if (!catBucket.groupsMap.has(normName)) {
              var clonedGid = typeof gid === "object"
                ? Object.assign({}, gid, { name: normName })
                : { name: normName };
              catBucket.groupsMap.set(normName, {
                group_identifier: clonedGid,
                items: []
              });
            }
            var gBucket = catBucket.groupsMap.get(normName);
            if (typeof gid === "object" && gid.icon) {
              gBucket.group_identifier.icon = gid.icon;
            }
            if (Array.isArray(grp.items)) {
              for (var ii = 0; ii < grp.items.length; ii++) {
                var itemId = String(grp.items[ii]);
                if (gBucket.items.indexOf(itemId) < 0) {
                  gBucket.items.push(itemId);
                }
              }
            }
          }
        }
      }
    }

    var categoriesOut = [];
    categoryMap.forEach(function (bucket) {
      var catOut = { category_name: bucket.category_name };
      if (bucket.groupsMap.size > 0) {
        catOut.groups = Array.from(bucket.groupsMap.values());
      }
      if (bucket.directItems.length > 0) {
        catOut.items = bucket.directItems;
      }
      categoriesOut.push(catOut);
    });

    if (categoriesOut.length === 0) return null;
    return {
      format_version: bestFormat,
      "minecraft:crafting_items_catalog": {
        categories: categoriesOut
      }
    };
  }

  function parseLangLines(text) {
    var entries = new Map();
    var lines = String(text || "").split(/\r?\n/);
    for (var i = 0; i < lines.length; i++) {
      var raw = lines[i];
      var trimmed = raw.trim();
      if (!trimmed || trimmed.indexOf("##") === 0) continue;
      var eqIdx = raw.indexOf("=");
      if (eqIdx <= 0) continue;
      var key = raw.slice(0, eqIdx).trim();
      var valPart = raw.slice(eqIdx + 1);
      // Preserve value and optional trailing comment cleanly
      entries.set(key, valPart);
    }
    return entries;
  }

  function serializeLangMap(map) {
    var out = [];
    map.forEach(function (val, key) {
      out.push(key + "=" + val);
    });
    return out.join("\n") + (out.length ? "\n" : "");
  }

  function deepMergeObjects(baseObj, overlayObj) {
    if (!overlayObj || typeof overlayObj !== "object" || Array.isArray(overlayObj)) {
      return Array.isArray(overlayObj) ? overlayObj.slice() : overlayObj;
    }
    var result = Array.isArray(baseObj) ? {} : Object.assign({}, baseObj || {});
    var keys = Object.keys(overlayObj);
    for (var i = 0; i < keys.length; i++) {
      var key = keys[i];
      var nextVal = overlayObj[key];
      var prevVal = result[key];
      if (nextVal && typeof nextVal === "object" && !Array.isArray(nextVal)) {
        var baseSub = (prevVal && typeof prevVal === "object" && !Array.isArray(prevVal)) ? prevVal : {};
        result[key] = deepMergeObjects(baseSub, nextVal);
      } else {
        result[key] = Array.isArray(nextVal) ? nextVal.slice() : nextVal;
      }
    }
    return result;
  }

  function extractAnimateEntryKey(entry) {
    if (typeof entry === "string") return entry;
    if (entry && typeof entry === "object") {
      var ks = Object.keys(entry);
      return ks.length > 0 ? ks[0] : "";
    }
    return "";
  }

  function mergePlayerEntityJson(baseJson, overlayJson, overlayCustomNsSet) {
    var merged = deepMergeObjects({}, baseJson);
    var isClient = !!(
      merged["minecraft:client_entity"] ||
      overlayJson["minecraft:client_entity"]
    );
    var isAttachable = !isClient && !!(
      merged["minecraft:attachable"] ||
      overlayJson["minecraft:attachable"]
    );
    var entityKey = isClient
      ? "minecraft:client_entity"
      : (isAttachable ? "minecraft:attachable" : "minecraft:entity");

    if (!merged[entityKey]) merged[entityKey] = {};
    var ovEntity = overlayJson[entityKey];
    if (!ovEntity || typeof ovEntity !== "object") {
      return merged;
    }

    if (overlayJson && typeof overlayJson.format_version === "string" && overlayJson.format_version.trim()) {
      if (!merged.format_version || compareVersions(overlayJson.format_version, merged.format_version) > 0) {
        merged.format_version = overlayJson.format_version;
      }
    }

    var target = merged[entityKey];
    if (!isClient && !isAttachable) {
      // BP player.json: preserve winner's base movement components; merge custom component_groups, events & properties
      if (ovEntity.component_groups) {
        target.component_groups = deepMergeObjects(ovEntity.component_groups, target.component_groups || {});
      }
      if (ovEntity.events) {
        target.events = deepMergeObjects(ovEntity.events, target.events || {});
      }
      if (!target.components && ovEntity.components) {
        target.components = deepMergeObjects({}, ovEntity.components);
      }
    }

    if (ovEntity.description) {
      if (!target.description) target.description = {};
      var keptCustomAnimKeys = new Set();

      if (ovEntity.description.animations && typeof ovEntity.description.animations === "object") {
        if (!target.description.animations) target.description.animations = {};
        Object.keys(ovEntity.description.animations).forEach(function (animKey) {
          var animRef = ovEntity.description.animations[animKey];
          var isBase = isBasePlayerMovementAnimKey(animKey, animRef, overlayCustomNsSet);
          // Winner always keeps base walking/jumping/idle; overlay adds ONLY custom ability/skill animations (or missing keys)
          if (!isBase && !Object.prototype.hasOwnProperty.call(target.description.animations, animKey)) {
            target.description.animations[animKey] = animRef;
            keptCustomAnimKeys.add(animKey);
          } else if (!Object.prototype.hasOwnProperty.call(target.description.animations, animKey) && !isClient) {
            target.description.animations[animKey] = animRef;
          }
        });
      }

      if (ovEntity.description.scripts && Array.isArray(ovEntity.description.scripts.animate)) {
        if (!target.description.scripts) target.description.scripts = {};
        var existingAnim = Array.isArray(target.description.scripts.animate)
          ? target.description.scripts.animate.slice()
          : [];
        var seenAnimKeys = new Set(existingAnim.map(function (a) { return extractAnimateEntryKey(a); }));
        var extraAnim = ovEntity.description.scripts.animate;
        for (var i = 0; i < extraAnim.length; i++) {
          var entry = extraAnim[i];
          var eKey = extractAnimateEntryKey(entry);
          if (!eKey || seenAnimKeys.has(eKey)) continue;
          var eRef = ovEntity.description.animations ? ovEntity.description.animations[eKey] : "";
          var isCustomEntry = keptCustomAnimKeys.has(eKey) || !isBasePlayerMovementAnimKey(eKey, eRef, overlayCustomNsSet);
          if (isCustomEntry) {
            existingAnim.push(entry);
            seenAnimKeys.add(eKey);
          }
        }
        target.description.scripts.animate = existingAnim;
      }

      // Non-destructively copy custom textures, geometry, particle_effects, sound_effects, and render_controllers
      var mapFields = ["textures", "geometry", "particle_effects", "sound_effects", "materials"];
      for (var mf = 0; mf < mapFields.length; mf++) {
        var field = mapFields[mf];
        if (ovEntity.description[field] && typeof ovEntity.description[field] === "object") {
          if (!target.description[field]) target.description[field] = {};
          Object.keys(ovEntity.description[field]).forEach(function (k) {
            if (!Object.prototype.hasOwnProperty.call(target.description[field], k)) {
              target.description[field][k] = ovEntity.description[field][k];
            }
          });
        }
      }

      if (Array.isArray(ovEntity.description.render_controllers)) {
        if (!Array.isArray(target.description.render_controllers)) {
          target.description.render_controllers = [];
        }
        var seenRc = new Set(target.description.render_controllers.map(function (rc) { return JSON.stringify(rc); }));
        for (var ri = 0; ri < ovEntity.description.render_controllers.length; ri++) {
          var rcItem = ovEntity.description.render_controllers[ri];
          var rcSig = JSON.stringify(rcItem);
          if (!seenRc.has(rcSig)) {
            target.description.render_controllers.push(rcItem);
            seenRc.add(rcSig);
          }
        }
      }

      if (ovEntity.description.properties && typeof ovEntity.description.properties === "object") {
        target.description.properties = Object.assign({}, ovEntity.description.properties, target.description.properties || {});
      }
    }
    return merged;
  }

  function hasCustomAbilityAnimations(parsedPlayerJson, customNsSet) {
    if (!parsedPlayerJson || typeof parsedPlayerJson !== "object") return false;
    var rootNode = parsedPlayerJson["minecraft:client_entity"] || parsedPlayerJson["minecraft:entity"] || parsedPlayerJson["minecraft:attachable"];
    if (!rootNode || !rootNode.description) return false;
    var anims = rootNode.description.animations;
    if (!anims || typeof anims !== "object") return false;
    var keys = Object.keys(anims);
    for (var i = 0; i < keys.length; i++) {
      if (!isBasePlayerMovementAnimKey(keys[i], anims[keys[i]], customNsSet)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Resolves a relative JS import specifier inside scripts/<slug>/ cleanly when files move into scripts/<slug>/...
   * Relative imports stay intact if the whole subtree moved into scripts/<slug>/, EXCEPT entries imported by the root barrel!
   */
  function rewriteScriptImportForBarrel(subpackSlug, entryPath) {
    var clean = normalizePath(entryPath).replace(/^scripts\//i, "");
    return "./" + subpackSlug + "/" + clean;
  }

  /**
   * Builds a complete Pre-Flight Read-Only Analysis across unpacked subpacks without modifying anything.
   */
  async function analyzePacks(packDescriptors, loadBufferFn, onProgress) {
    var allSubpacks = [];
    var packSummaries = [];
    var globalWarnings = [];
    var totalCompressed = 0;
    var totalUncompressed = 0;
    var highestEngineVersion = [1, 20, 0];

    for (var i = 0; i < packDescriptors.length; i++) {
      var desc = packDescriptors[i];
      totalCompressed += desc.sizeBytes || 0;
      if (onProgress) {
        onProgress(Math.round((i / packDescriptors.length) * 60), "Scanning " + desc.name + "...");
      }
      var buffer = await loadBufferFn(desc, i);
      var extracted = await extractSubpacksFromBuffer(buffer, desc, i);
      buffer = null; // allow immediate GC of raw ZIP buffer

      totalUncompressed += extracted.uncompressedBytes;
      for (var w = 0; w < extracted.warnings.length; w++) {
        globalWarnings.push(extracted.warnings[w]);
      }

      var hasBp = extracted.subpacks.some(function (s) { return s.type === "BP"; });
      var hasRp = extracted.subpacks.some(function (s) { return s.type === "RP"; });
      var detectedKind = hasBp && hasRp ? "Add-on (BP + RP)" : (hasBp ? "Behavior Pack" : (hasRp ? "Resource Pack" : "Archive"));
      var firstIcon = null;
      var minEng = [1, 20, 0];
      var scriptMods = [];

      for (var s = 0; s < extracted.subpacks.length; s++) {
        var sp = extracted.subpacks[s];
        allSubpacks.push(sp);
        if (!firstIcon && sp.iconDataUri) firstIcon = sp.iconDataUri;
        if (compareVersions(sp.minEngineVersion, minEng) > 0) minEng = sp.minEngineVersion;
        if (compareVersions(sp.minEngineVersion, highestEngineVersion) > 0) highestEngineVersion = sp.minEngineVersion;
        for (var sd = 0; sd < sp.scriptDeps.length; sd++) {
          scriptMods.push(sp.scriptDeps[sd].moduleName + "@" + sp.scriptDeps[sd].version);
        }
      }

      if (extracted.subpacks.length === 0) {
        globalWarnings.push("'" + desc.name + "' has no valid Bedrock manifest.json inside it.");
      }

      packSummaries.push({
        packIndex: i,
        name: desc.name,
        detectedType: detectedKind,
        subpackCount: extracted.subpacks.length,
        iconDataUri: firstIcon,
        minEngineVersion: minEng,
        scriptDependencies: Array.from(new Set(scriptMods)),
        uncompressedBytes: extracted.uncompressedBytes
      });
    }

    if (onProgress) onProgress(70, "Detecting pack layers, sounds, and creative groups...");

    var packContext = collectPackCustomContext(allSubpacks);

    // Detect per-pack modular options (WORLD_TEXTURES, TEXTURES, ANIMATIONS, USER_TEXTURE_INTERFACE, SCRIPT, SOUNDS, MOD_OBJECTS)
    var packOptionSets = new Map(); // packIndex -> Set<optionKey>
    var packLayerCounts = new Map(); // packIndex -> Object<optionKey, number>
    var packVanillaSounds = new Map(); // packIndex -> number
    var packCustomSounds = new Map();  // packIndex -> number
    var hasAnyCraftingCatalog = false;
    for (var pi = 0; pi < packSummaries.length; pi++) {
      packOptionSets.set(pi, new Set());
      packLayerCounts.set(pi, {});
      packVanillaSounds.set(pi, 0);
      packCustomSounds.set(pi, 0);
    }
    function bumpLayerCount(packIdx, layerKey) {
      var bucket = packLayerCounts.get(packIdx);
      if (!bucket) return;
      bucket[layerKey] = (bucket[layerKey] || 0) + 1;
    }

    // Build path collision & identifier tables across BP and RP separately
    var pathBuckets = new Map(); // key = scope + "::" + lowerPath
    var idBuckets = new Map();   // key = scope + "::" + kind + "::" + id
    var atlasShortnameBuckets = new Map(); // key = item_texture/terrain_texture + "::" + shortname
    var soundDefKeyBuckets = new Map(); // key = sound definition key
    var jsoncFixFiles = [];
    var brokenJsonFiles = [];
    var soundDefsPathsToRepair = 0;
    var uiDefsCount = 0;
    var caseMismatches = [];
    var missingReferences = [];
    var sharedRegistriesTouched = new Set();
    var playerJsonOwners = [];
    var autoDedupCount = 0;

    // Build archive lowercase file lookups per scope for broken-link & case checking
    var scopeFileMaps = { BP: new Map(), RP: new Map() };
    for (var spIdx = 0; spIdx < allSubpacks.length; spIdx++) {
      var sub = allSubpacks[spIdx];
      var scMap = scopeFileMaps[sub.type] || scopeFileMaps.RP;
      sub.files.forEach(function (fileObj) {
        scMap.set(fileObj.lowerPath, fileObj.relPath);
      });
    }

    for (var k = 0; k < allSubpacks.length; k++) {
      var spk = allSubpacks[k];
      var optsForPack = packOptionSets.get(spk.packIndex);
      var nsSetForPack = packContext.customNamespacesByPack.get(spk.packIndex);
      var refSetForPack = packContext.customAssetRefsByPack.get(spk.packIndex);

      spk.files.forEach(function (fileObj) {
        var lp = fileObj.lowerPath;
        if (lp === "manifest.json" || lp === "pack_icon.png") return;
        if (lp.indexOf("scripts/") === 0) {
          optsForPack.add("SCRIPT");
          return; // handled in script isolation section
        }

        if (lp === "item_catalog/crafting_item_catalog.json") {
          hasAnyCraftingCatalog = true;
          optsForPack.add("MOD_OBJECTS");
        }

        if (SHARED_REGISTRY_FILES.has(lp) || (lp.indexOf("texts/") === 0 && lp.endsWith(".lang"))) {
          sharedRegistriesTouched.add(spk.type + ":" + fileObj.relPath);
          if (lp === "ui/_ui_defs.json" || lp === "ui/_global_variables.json") {
            optsForPack.add("USER_TEXTURE_INTERFACE");
            if (lp === "ui/_ui_defs.json") uiDefsCount++;
          } else if (lp === "biomes_client.json" || lp === "textures/flipbook_textures.json") {
            optsForPack.add("WORLD_TEXTURES");
          } else if (lp === "functions/tick.json") {
            optsForPack.add("MOD_OBJECTS");
          } else if (lp === "textures/textures_list.json") {
            optsForPack.add("TEXTURES");
          }
          if (lp.endsWith(".json")) {
            var regParse = tryParseJsonc(decodeFileText(fileObj));
            if (!regParse.ok) {
              brokenJsonFiles.push(spk.packName + " → " + fileObj.relPath + " (" + regParse.error + ")");
            } else {
              if (regParse.wasSanitized) {
                jsoncFixFiles.push(spk.packName + " → " + fileObj.relPath);
              }
              if (lp === "blocks.json" && regParse.value && typeof regParse.value === "object") {
                var bKeys = Object.keys(regParse.value);
                for (var bi = 0; bi < bKeys.length; bi++) {
                  if (bKeys[bi] === "format_version") continue;
                  if (isKeyCustomModScoped(bKeys[bi], regParse.value[bKeys[bi]], nsSetForPack, refSetForPack)) {
                    optsForPack.add("MOD_OBJECTS");
                  } else {
                    optsForPack.add("WORLD_TEXTURES");
                  }
                }
              }
              if (lp === "sounds/sound_definitions.json" && regParse.value && regParse.value.sound_definitions) {
                var sdRepairScan = repairSoundDefinitionsPaths(regParse.value);
                if (sdRepairScan.repairedCount > 0) {
                  soundDefsPathsToRepair += sdRepairScan.repairedCount;
                }
                var sdObj = regParse.value.sound_definitions;
                Object.keys(sdObj).forEach(function (sdKey) {
                  var isCustomSnd = !isVanillaSoundKey(sdKey) || isKeyCustomModScoped(sdKey, sdObj[sdKey], nsSetForPack, refSetForPack);
                  if (isCustomSnd) {
                    packCustomSounds.set(spk.packIndex, (packCustomSounds.get(spk.packIndex) || 0) + 1);
                    optsForPack.add("MOD_OBJECTS");
                  } else {
                    packVanillaSounds.set(spk.packIndex, (packVanillaSounds.get(spk.packIndex) || 0) + 1);
                    optsForPack.add("SOUNDS");
                  }
                  if (!soundDefKeyBuckets.has(sdKey)) soundDefKeyBuckets.set(sdKey, []);
                  soundDefKeyBuckets.get(sdKey).push({
                    packIndex: spk.packIndex,
                    packName: spk.packName,
                    isCustomSound: isCustomSnd,
                    valueJson: JSON.stringify(sdObj[sdKey])
                  });
                });
              }
              if (lp === "textures/item_texture.json" || lp === "textures/terrain_texture.json") {
                var texData = regParse.value && regParse.value.texture_data;
                if (texData && typeof texData === "object") {
                  Object.keys(texData).forEach(function (shortName) {
                    if (isKeyCustomModScoped(shortName, texData[shortName], nsSetForPack, refSetForPack)) {
                      optsForPack.add("MOD_OBJECTS");
                    } else if (lp === "textures/terrain_texture.json") {
                      optsForPack.add("WORLD_TEXTURES");
                    } else {
                      optsForPack.add("TEXTURES");
                    }
                    var bucketKey = lp + "::" + shortName;
                    if (!atlasShortnameBuckets.has(bucketKey)) atlasShortnameBuckets.set(bucketKey, []);
                    atlasShortnameBuckets.get(bucketKey).push({
                      packIndex: spk.packIndex,
                      packName: spk.packName,
                      valueJson: JSON.stringify(texData[shortName])
                    });
                    // Verify texture paths exist & check case-sensitivity / redundant extension
                    var entryObj = texData[shortName];
                    var rawTexList = [];
                    if (entryObj && typeof entryObj.textures === "string") rawTexList.push(entryObj.textures);
                    else if (entryObj && Array.isArray(entryObj.textures)) {
                      for (var ti = 0; ti < entryObj.textures.length; ti++) {
                        var tItem = entryObj.textures[ti];
                        if (typeof tItem === "string") rawTexList.push(tItem);
                        else if (tItem && typeof tItem.path === "string") rawTexList.push(tItem.path);
                      }
                    }
                    for (var rti = 0; rti < rawTexList.length; rti++) {
                      var rawTex = normalizePath(rawTexList[rti]);
                      if (!rawTex) continue;
                      var noExt = rawTex.replace(/\.(png|tga|jpg|jpeg)$/i, "");
                      if (rawTex !== noExt) {
                        caseMismatches.push({
                          packName: spk.packName,
                          file: fileObj.relPath,
                          detail: "Trimmed extension on '" + rawTex + "'"
                        });
                      }
                      var candidates = [noExt + ".png", noExt + ".tga", noExt + ".jpg", rawTex];
                      var foundCase = false;
                      for (var ci = 0; ci < candidates.length; ci++) {
                        var cand = candidates[ci];
                        if (scopeFileMaps.RP.has(cand.toLowerCase())) {
                          foundCase = true;
                          var actual = scopeFileMaps.RP.get(cand.toLowerCase());
                          if (actual !== cand) {
                            caseMismatches.push({
                              packName: spk.packName,
                              file: fileObj.relPath,
                              detail: "'" + cand + "' → '" + actual + "'"
                            });
                          }
                          break;
                        }
                      }
                      if (!foundCase && rawTex.indexOf("textures/") === 0 && !spk.files.has(rawTex)) {
                        if (rawTex.indexOf("/custom") >= 0 || spk.files.size > 0) {
                          var isLikelyVanilla = /^textures\/(blocks|items|entity|ui|environment|particle)\//.test(noExt.toLowerCase());
                          if (!isLikelyVanilla) {
                            missingReferences.push(spk.packName + " (" + fileObj.relPath + "): missing texture '" + rawTex + "'");
                          }
                        }
                      }
                    }
                  });
                }
              }
            }
          }
          return;
        }

        var fileLayer = classifyFileLayer(spk, fileObj, packContext);
        if (lp.indexOf("texts/") !== 0) {
          optsForPack.add(fileLayer);
          if (fileLayer !== "SCRIPT") {
            bumpLayerCount(spk.packIndex, fileLayer);
          }
          if (fileLayer === "SOUNDS") {
            packVanillaSounds.set(spk.packIndex, (packVanillaSounds.get(spk.packIndex) || 0) + 1);
          } else if (fileLayer === "MOD_OBJECTS" && lp.indexOf("sounds/") === 0) {
            packCustomSounds.set(spk.packIndex, (packCustomSounds.get(spk.packIndex) || 0) + 1);
          }
        }

        if (isVanillaOverridePath(lp)) {
          playerJsonOwners.push({
            packIndex: spk.packIndex,
            packName: spk.packName,
            relPath: fileObj.relPath,
            scope: spk.type
          });
        }

        // JSON check & identifier extraction
        if (lp.endsWith(".json")) {
          var parsedFile = tryParseJsonc(decodeFileText(fileObj));
          if (!parsedFile.ok) {
            brokenJsonFiles.push(spk.packName + " → " + fileObj.relPath + " (" + parsedFile.error + ")");
          } else {
            if (parsedFile.wasSanitized) {
              jsoncFixFiles.push(spk.packName + " → " + fileObj.relPath);
            }
            var extractedId = isVanillaOverridePath(lp) ? null : extractBedrockIdentifier(parsedFile.value, fileObj.relPath);
            if (extractedId && extractedId.id) {
              var idKey = spk.type + "::" + extractedId.kind + "::" + extractedId.id.toLowerCase();
              if (!idBuckets.has(idKey)) idBuckets.set(idKey, []);
              idBuckets.get(idKey).push({
                packIndex: spk.packIndex,
                packName: spk.packName,
                nsPrefix: spk.nsPrefix,
                scope: spk.type,
                kind: extractedId.kind,
                identifier: extractedId.id,
                relPath: fileObj.relPath,
                crc32: fileObj.crc32
              });
            }
          }
        }

        var bucketKey = spk.type + "::" + lp;
        if (!pathBuckets.has(bucketKey)) {
          pathBuckets.set(bucketKey, []);
        }
        pathBuckets.get(bucketKey).push({
          subpack: spk,
          fileObj: fileObj,
          layer: fileLayer
        });
      });
    }

    if (hasAnyCraftingCatalog && compareVersions(highestEngineVersion, [1, 21, 60]) < 0) {
      highestEngineVersion = [1, 21, 60];
    }

    // Classify file conflicts vs byte-identical auto-dedup
    var fileConflicts = [];
    pathBuckets.forEach(function (entries, bucketKey) {
      if (entries.length <= 1) return;
      var byPack = new Map();
      for (var i = 0; i < entries.length; i++) {
        if (!byPack.has(entries[i].subpack.packIndex)) {
          byPack.set(entries[i].subpack.packIndex, entries[i]);
        }
      }
      var uniqueEntries = Array.from(byPack.values());
      if (uniqueEntries.length <= 1) return;

      var firstSig = uniqueEntries[0].fileObj.size + ":" + uniqueEntries[0].fileObj.crc32;
      var allIdentical = uniqueEntries.every(function (e) {
        return (e.fileObj.size + ":" + e.fileObj.crc32) === firstSig;
      });

      if (allIdentical) {
        autoDedupCount += (uniqueEntries.length - 1);
        return;
      }

      var sample = uniqueEntries[0];
      var lower = sample.fileObj.lowerPath;
      var category = "definition";
      if (lower.indexOf("textures/ui/") === 0 || lower.indexOf("ui/") === 0) category = "ui";
      else if (isPreviewableImage(lower) || lower.endsWith(".tga")) category = "texture";
      else if (isVanillaOverridePath(lower)) category = "vanilla_override";
      else if (lower.indexOf("models/") === 0) category = "model";
      else if (lower.indexOf("sounds/") === 0) category = "sound";

      // If custom mod audio/animation file actually conflicts across 2 packs, promote SOUNDS option so user can choose Option 1 vs Option 2
      if (category === "sound") {
        for (var sc = 0; sc < uniqueEntries.length; sc++) {
          packOptionSets.get(uniqueEntries[sc].subpack.packIndex).add("SOUNDS");
        }
      }

      var candidates = uniqueEntries.map(function (e) {
        var previewUri = null;
        if (isPreviewableImage(e.fileObj.lowerPath) && e.fileObj.bytes.length <= 384 * 1024) {
          previewUri = "data:" + mimeFromImagePath(e.fileObj.relPath) + ";base64," + uint8ToBase64(e.fileObj.bytes);
        }
        return {
          packIndex: e.subpack.packIndex,
          packName: e.subpack.packName,
          sizeBytes: e.fileObj.size,
          previewDataUri: previewUri,
          sourceLayer: category === "sound" ? "SOUNDS" : e.layer
        };
      });

      fileConflicts.push({
        conflictId: bucketKey,
        scope: sample.subpack.type,
        relativePath: sample.fileObj.relPath,
        category: category,
        sourceLayer: category === "sound" ? "SOUNDS" : sample.layer,
        candidates: candidates
      });
    });

    // Sound definition key conflicts (sound_definitions.json Option 1 vs Option 2)
    soundDefKeyBuckets.forEach(function (owners, sdKey) {
      var byPack = new Map();
      for (var i = 0; i < owners.length; i++) {
        if (!byPack.has(owners[i].packIndex)) byPack.set(owners[i].packIndex, owners[i]);
      }
      var unique = Array.from(byPack.values());
      if (unique.length <= 1) return;
      var val0 = unique[0].valueJson;
      if (unique.every(function (o) { return o.valueJson === val0; })) return;
      // Ensure overlapping sound key exposes SOUNDS picker cleanly
      for (var ui = 0; ui < unique.length; ui++) {
        packOptionSets.get(unique[ui].packIndex).add("SOUNDS");
      }
      fileConflicts.push({
        conflictId: "RP::sound_def::" + sdKey,
        scope: "RP",
        relativePath: "Sound: " + sdKey,
        category: "sound_key",
        sourceLayer: "SOUNDS",
        candidates: unique.map(function (u) {
          return {
            packIndex: u.packIndex,
            packName: u.packName,
            sizeBytes: u.valueJson.length,
            previewDataUri: null,
            sourceLayer: "SOUNDS"
          };
        })
      });
    });

    // Sort Conflict Center so visual Texture / Player Movement / UI / Sound pickers appear first cleanly
    var catPriority = { texture: 0, vanilla_override: 1, ui: 2, sound: 3, sound_key: 4, model: 5, definition: 6 };
    fileConflicts.sort(function (a, b) {
      return (catPriority[a.category] || 9) - (catPriority[b.category] || 9);
    });

    // Classify scripts per pack before finalizing detectedOptions so PLAYER_ABILITY_SCRIPT / OBJECT_ONLY_SCRIPT / SCRIPT are exact
    var scriptPacks = [];
    var scriptWarnings = [];
    var missingScriptDepsSet = new Set();
    var legacyScriptFilesCount = 0;
    var serverMajorVersions = new Map(); // moduleName -> Set<major>
    var serverAllVersions = new Map();   // moduleName -> Set<raw>

    for (var si = 0; si < allSubpacks.length; si++) {
      var spScript = allSubpacks[si];
      if (spScript.type !== "BP") continue;
      var jsFiles = [];
      spScript.files.forEach(function (f) {
        if (f.lowerPath.indexOf("scripts/") === 0 && (f.lowerPath.endsWith(".js") || f.lowerPath.endsWith(".mjs"))) {
          jsFiles.push(f);
        }
      });
      if (jsFiles.length === 0 && !spScript.scriptEntry) continue;

      var legacyHits = [];
      var nsSetScr = packContext.customNamespacesByPack.get(spScript.packIndex);
      var roleCounts = { PLAYER_ABILITY_SCRIPT: 0, OBJECT_ONLY_SCRIPT: 0, SCRIPT: 0, SHARED_HELPER: 0 };
      for (var ji = 0; ji < jsFiles.length; ji++) {
        var code = decodeFileText(jsFiles[ji]);
        var sClass = classifyScriptFile(code, jsFiles[ji].relPath, nsSetScr);
        roleCounts[sClass] = (roleCounts[sClass] || 0) + 1;
        var legacy = detectLegacyScriptPatterns(code);
        for (var li = 0; li < legacy.length; li++) {
          legacyHits.push(jsFiles[ji].relPath + ": " + legacy[li]);
        }
        var modPreview = modernizeLegacyScriptCode(code);
        if (modPreview.changed) {
          legacyScriptFilesCount++;
        }
        var imports = extractScriptImports(modPreview.code);
        for (var ii = 0; ii < imports.length; ii++) {
          var imp = imports[ii];
          if (imp.indexOf("@minecraft/") === 0) {
            var declared = spScript.scriptDeps.some(function (d) { return d.moduleName === imp; });
            if (!declared) {
              missingScriptDepsSet.add(imp);
              scriptWarnings.push(spScript.packName + " imports '" + imp + "' in " + jsFiles[ji].relPath + " without declaring it in manifest dependencies (auto-fixable).");
            }
          }
        }
      }

      var optBucket = packOptionSets.get(spScript.packIndex);
      var packScriptRole = "SCRIPT";
      if (roleCounts.PLAYER_ABILITY_SCRIPT > 0) {
        optBucket.add("PLAYER_ABILITY_SCRIPT");
        for (var pc = 0; pc < roleCounts.PLAYER_ABILITY_SCRIPT; pc++) {
          bumpLayerCount(spScript.packIndex, "PLAYER_ABILITY_SCRIPT");
        }
        if (roleCounts.SCRIPT === 0) {
          optBucket.delete("SCRIPT");
          packScriptRole = "PLAYER_ABILITY_SCRIPT";
        } else {
          optBucket.add("SCRIPT");
          packScriptRole = "MIXED_SCRIPTS";
        }
      } else if (roleCounts.OBJECT_ONLY_SCRIPT > 0 && roleCounts.SCRIPT === 0) {
        optBucket.delete("SCRIPT");
        optBucket.add("MOD_OBJECTS");
        packScriptRole = "OBJECT_ONLY_SCRIPT";
      } else {
        optBucket.add("SCRIPT");
        packScriptRole = "SCRIPT";
      }
      for (var oc = 0; oc < (roleCounts.OBJECT_ONLY_SCRIPT || 0); oc++) {
        bumpLayerCount(spScript.packIndex, "MOD_OBJECTS");
      }
      for (var sc = 0; sc < (roleCounts.SCRIPT || 0) + (roleCounts.SHARED_HELPER || 0); sc++) {
        if (packScriptRole === "SCRIPT" || packScriptRole === "MIXED_SCRIPTS") {
          bumpLayerCount(spScript.packIndex, "SCRIPT");
        }
      }

      for (var dIdx = 0; dIdx < spScript.scriptDeps.length; dIdx++) {
        var depObj = spScript.scriptDeps[dIdx];
        if (!serverMajorVersions.has(depObj.moduleName)) serverMajorVersions.set(depObj.moduleName, new Set());
        if (!serverAllVersions.has(depObj.moduleName)) serverAllVersions.set(depObj.moduleName, new Set());
        var parsedSem = parseSemverString(depObj.version);
        if (parsedSem) {
          serverMajorVersions.get(depObj.moduleName).add(parsedSem.major + (parsedSem.prerelease ? "-beta" : ""));
        } else {
          serverMajorVersions.get(depObj.moduleName).add(depObj.version);
        }
        serverAllVersions.get(depObj.moduleName).add(depObj.version);
      }

      scriptPacks.push({
        packIndex: spScript.packIndex,
        packName: spScript.packName,
        entryFile: spScript.scriptEntry || (jsFiles[0] ? jsFiles[0].relPath : null),
        jsFileCount: jsFiles.length,
        scriptRole: packScriptRole,
        playerAbilityFileCount: roleCounts.PLAYER_ABILITY_SCRIPT,
        objectOnlyFileCount: roleCounts.OBJECT_ONLY_SCRIPT,
        dependencies: spScript.scriptDeps,
        legacyWarnings: legacyHits
      });
    }

    // Finalize detectedOptions + plain-English pack role labels on packSummaries
    var hasModPacksCount = 0;
    var hasVisualOnlyPacksCount = 0;
    var hasWorldOrTextureOverrides = false;
    for (var ps = 0; ps < packSummaries.length; ps++) {
      var sum = packSummaries[ps];
      var optSet = packOptionSets.get(ps);
      var orderedOpts = ALL_PACK_OPTIONS.filter(function (o) { return optSet.has(o); });
      if (orderedOpts.length === 0) orderedOpts = ["TEXTURES"];
      sum.detectedOptions = orderedOpts;
      var rawCounts = packLayerCounts.get(ps) || {};
      var cleanedCounts = {};
      orderedOpts.forEach(function (o) {
        if (rawCounts[o] > 0) cleanedCounts[o] = rawCounts[o];
      });
      sum.layerCounts = cleanedCounts;
      var hasModRole = optSet.has("MOD_OBJECTS") || optSet.has("SCRIPT") || optSet.has("PLAYER_ABILITY_SCRIPT");
      var hasUiRole = optSet.has("USER_TEXTURE_INTERFACE");
      var hasAnimRole = optSet.has("ANIMATIONS");
      var hasTexRole = optSet.has("WORLD_TEXTURES") || optSet.has("TEXTURES");
      if (hasModRole) hasModPacksCount++;
      else hasVisualOnlyPacksCount++;
      if (optSet.has("WORLD_TEXTURES") || optSet.has("TEXTURES") || hasUiRole) hasWorldOrTextureOverrides = true;

      if (hasModRole && (hasTexRole || hasAnimRole || hasUiRole)) {
        sum.detectedType = "Add-on + Texture Mix";
      } else if (hasModRole) {
        sum.detectedType = "Content Mod";
      } else if (hasUiRole && !optSet.has("WORLD_TEXTURES") && !optSet.has("TEXTURES")) {
        sum.detectedType = "UI Texture Pack";
      } else if (hasAnimRole && !hasTexRole) {
        sum.detectedType = "Animation Pack";
      } else if (hasAnimRole && hasTexRole) {
        sum.detectedType = "Animations + Textures";
      } else if (optSet.has("SOUNDS") && !hasTexRole && !hasAnimRole) {
        sum.detectedType = "Sound Pack";
      } else if (hasTexRole || hasUiRole) {
        sum.detectedType = "Texture Pack";
      }
    }

    var bundleScenario = "MIXED_BUNDLE";
    if (hasModPacksCount === 0) {
      bundleScenario = "TEXTURE_PLUS_TEXTURE";
    } else if (hasVisualOnlyPacksCount === 0 && !hasWorldOrTextureOverrides) {
      bundleScenario = "MOD_PLUS_MOD";
    } else if (hasModPacksCount >= 1 && hasVisualOnlyPacksCount >= 1 && packSummaries.length === 2) {
      bundleScenario = "TEXTURE_PLUS_MOD";
    } else if (hasModPacksCount === 1 && hasVisualOnlyPacksCount >= 1) {
      bundleScenario = "TEXTURE_PLUS_MOD";
    }

    // Identifier conflicts (exclude identical definitions across packs)
    var idConflicts = [];
    idBuckets.forEach(function (owners, idKey) {
      var byPack = new Map();
      for (var i = 0; i < owners.length; i++) {
        if (!byPack.has(owners[i].packIndex)) byPack.set(owners[i].packIndex, owners[i]);
      }
      var unique = Array.from(byPack.values());
      if (unique.length <= 1) return;
      var sig0 = unique[0].crc32;
      if (unique.every(function (o) { return o.crc32 === sig0; })) return;
      idConflicts.push({
        conflictId: idKey,
        scope: unique[0].scope,
        kind: unique[0].kind,
        identifier: unique[0].identifier,
        candidates: unique.map(function (u) {
          return {
            packIndex: u.packIndex,
            packName: u.packName,
            relPath: u.relPath
          };
        })
      });
    });

    // Atlas shortname collisions
    var atlasCollisions = 0;
    atlasShortnameBuckets.forEach(function (list) {
      var packs = new Set(list.map(function (x) { return x.packIndex; }));
      if (packs.size <= 1) return;
      var val0 = list[0].valueJson;
      if (!list.every(function (x) { return x.valueJson === val0; })) {
        atlasCollisions++;
      }
    });

    // Script API mismatch summary computed after scriptPacks classification above

    var hasMajorScriptMismatch = false;
    var hasMinorScriptDifference = false;
    serverMajorVersions.forEach(function (majSet, modName) {
      if (majSet.size > 1) {
        hasMajorScriptMismatch = true;
        scriptWarnings.push("Different '" + modName + "' script engine versions across mods: " + Array.from(serverAllVersions.get(modName)).join(" vs "));
      } else if (serverAllVersions.get(modName).size > 1) {
        hasMinorScriptDifference = true;
        scriptWarnings.push("Aligned '" + modName + "' minor script version (" + Array.from(serverAllVersions.get(modName)).join(", ") + ") to newest compatible.");
      }
    });

    for (var spw = 0; spw < scriptPacks.length; spw++) {
      for (var lw = 0; lw < scriptPacks[spw].legacyWarnings.length; lw++) {
        scriptWarnings.push(scriptPacks[spw].packName + " — " + scriptPacks[spw].legacyWarnings[lw]);
      }
    }

    // Build categorized Plain-English Planned Compatibility Changes (Make Compatible)
    var plannedFixes = [];
    plannedFixes.push({
      id: "MANIFEST_UUID_LINK",
      category: "Pack Linking",
      title: "Generate Fresh Pack IDs & Link BP ↔ RP",
      description: "Prevents duplicate-pack install failures and wires Behavior + Resource packs together.",
      affectedCount: Math.max(1, allSubpacks.length),
      enabledByDefault: true
    });
    plannedFixes.push({
      id: "ENGINE_VERSION_ALIGN",
      category: "Version",
      title: "Match Minecraft Version (" + formatVersionTuple(highestEngineVersion) + ")",
      description: "Sets a single compatible minimum game version across all merged packs.",
      affectedCount: allSubpacks.length,
      enabledByDefault: true
    });
    if (autoDedupCount > 0) {
      plannedFixes.push({
        id: "AUTO_DEDUP_IDENTICAL",
        category: "Cleanup",
        title: "Skip " + autoDedupCount + " Exact Duplicate File" + (autoDedupCount === 1 ? "" : "s"),
        description: "Automatically removes identical duplicate files so Conflict Center stays clean.",
        affectedCount: autoDedupCount,
        enabledByDefault: true
      });
    }
    if (sharedRegistriesTouched.size > 0 || hasAnyCraftingCatalog) {
      plannedFixes.push({
        id: "DEEP_MERGE_REGISTRIES",
        category: "Registries & Menus",
        title: "Combine All Lists, Names & Texts Safely",
        description: "Merges block lists, item textures, sounds, language files, and UI definitions without overwriting.",
        affectedCount: Math.max(1, sharedRegistriesTouched.size),
        enabledByDefault: true
      });
      plannedFixes.push({
        id: "CRAFTING_CATALOG_MERGE",
        category: "Creative Inventory",
        title: "Keep Creative Inventory '+' Sub-Groups Intact",
        description: "Merges creative item catalogs and protects menu groups so modded planks, swords, and items stay inside their proper sections.",
        affectedCount: Math.max(1, hasModPacksCount),
        enabledByDefault: true
      });
    }
    if (playerJsonOwners.length > 1) {
      plannedFixes.push({
        id: "PLAYER_VANILLA_MERGE",
        category: "Player & Animations",
        title: "Keep Custom Ability Animations While Winner Controls Walk/Jump",
        description: "Your picked pack wins base walking, jumping & idle poses while other mods' custom skill/ability animations stay preserved.",
        affectedCount: playerJsonOwners.length,
        enabledByDefault: true
      });
    }
    if (idConflicts.length > 0 || atlasCollisions > 0) {
      plannedFixes.push({
        id: "ID_PREFIX_PROPAGATE",
        category: "Mod Compatibility",
        title: "Auto-Rename Clashing Mod Item/Block IDs",
        description: "Prevents overlapping custom items/blocks from breaking each other and updates recipes, loot, catalogs & names.",
        affectedCount: idConflicts.length + atlasCollisions,
        enabledByDefault: true
      });
    }
    if (caseMismatches.length > 0 || fileConflicts.length > 0) {
      plannedFixes.push({
        id: "ASSET_CASE_RELINK",
        category: "Textures & Sounds",
        title: "Fix Texture Paths & Relink Renamed Assets",
        description: "Repairs lowercase/uppercase texture mismatches and keeps custom references working if files are renamed.",
        affectedCount: Math.max(caseMismatches.length, 1),
        enabledByDefault: true
      });
    }
    if (scriptPacks.length > 0) {
      plannedFixes.push({
        id: "SCRIPT_ISOLATE_BARREL",
        category: "Mod Scripts",
        title: "Keep Every Kept Mod Script Separate & Safe",
        description: "Runs each mod's scripts in an isolated fault-tolerant loader so one error cannot crash other mods.",
        affectedCount: scriptPacks.length,
        enabledByDefault: true
      });
    }
    if (missingScriptDepsSet.size > 0) {
      plannedFixes.push({
        id: "SCRIPT_AUTO_DEPS_HEAL",
        category: "Mod Scripts",
        title: "Auto-Declare " + missingScriptDepsSet.size + " Missing Script API Module" + (missingScriptDepsSet.size === 1 ? "" : "s"),
        description: "Automatically adds missing @minecraft/* entries to manifest.json so scripts don't crash on startup.",
        affectedCount: missingScriptDepsSet.size,
        enabledByDefault: true
      });
    }
    if (legacyScriptFilesCount > 0) {
      plannedFixes.push({
        id: "SCRIPT_API_MODERNIZE",
        category: "Mod Scripts",
        title: "Modernize " + legacyScriptFilesCount + " Legacy Script File" + (legacyScriptFilesCount === 1 ? "" : "s"),
        description: "Upgrades old mojang-minecraft imports and deprecated world.events calls for newer Minecraft versions.",
        affectedCount: legacyScriptFilesCount,
        enabledByDefault: true
      });
    }
    if (soundDefsPathsToRepair > 0) {
      plannedFixes.push({
        id: "SOUND_DEFS_REPAIR",
        category: "Audio Repair",
        title: "Fix " + soundDefsPathsToRepair + " Broken Sound Path" + (soundDefsPathsToRepair === 1 ? "" : "s"),
        description: "Removes invalid .ogg/.wav/.fsb extensions and backslashes inside sound_definitions.json so audio plays properly.",
        affectedCount: soundDefsPathsToRepair,
        enabledByDefault: true
      });
    }
    if (uiDefsCount > 0) {
      plannedFixes.push({
        id: "UI_DEFS_AUTO_SYNC",
        category: "UI Repair",
        title: "Verify & Clean UI Definition Paths",
        description: "Normalizes slashes, fixes casing, and removes missing dead screen entries from ui/_ui_defs.json.",
        affectedCount: uiDefsCount,
        enabledByDefault: true
      });
    }
    if (idConflicts.some(function (ic) { return ic.kind === "recipe"; })) {
      plannedFixes.push({
        id: "RECIPE_IDENTIFIER_DEDUPE",
        category: "Recipes",
        title: "Separate Clashing Crafting Recipe IDs",
        description: "Gives duplicate recipe identifiers unique prefixes so both mods' crafting recipes stay unlocked.",
        affectedCount: idConflicts.filter(function (ic) { return ic.kind === "recipe"; }).length,
        enabledByDefault: true
      });
    }
    if (jsoncFixFiles.length > 0) {
      plannedFixes.push({
        id: "JSONC_SCHEMA_SANITIZE",
        category: "File Repair",
        title: "Clean " + jsoncFixFiles.length + " Commented Add-on File" + (jsoncFixFiles.length === 1 ? "" : "s"),
        description: "Safely removes comments and trailing commas so mod files merge without JSON errors.",
        affectedCount: jsoncFixFiles.length,
        enabledByDefault: true
      });
    }

    // Smart Load-Order Advisor: rank focused visual overrides/player animations above broad base packs while keeping mod order stable
    var recommendedPackOrder = packSummaries.map(function (p) { return p.packIndex; });
    var recommendedOrderReason = "";
    if (packSummaries.length >= 2) {
      var roleScoreForIndex = function (idx) {
        var oSet = packOptionSets.get(idx) || new Set();
        var isMod = oSet.has("MOD_OBJECTS") || oSet.has("SCRIPT") || oSet.has("PLAYER_ABILITY_SCRIPT");
        var hasAnim = oSet.has("ANIMATIONS");
        var hasUi = oSet.has("USER_TEXTURE_INTERFACE");
        var hasWorld = oSet.has("WORLD_TEXTURES");
        var hasTex = oSet.has("TEXTURES");
        // Lower score = placed closer to #1 (top priority)
        if (!isMod && hasUi && !hasWorld && !hasTex) return 10; // Focused UI pack on top
        if (!isMod && hasTex && !hasWorld && !hasAnim) return 20; // Focused item/sword pack above broad terrain packs
        if (!isMod && hasAnim && !hasWorld) return 25; // Focused animation pack on top
        if (!isMod && (hasAnim || hasTex) && hasWorld) return 40; // Broad visual/animation overhaul
        if (isMod && (hasAnim || hasTex || hasWorld)) return 55; // Add-on + texture mix
        if (isMod) return 60; // Pure content add-on
        return 50;
      };
      var sortedOrder = recommendedPackOrder.slice().sort(function (a, b) {
        var sa = roleScoreForIndex(a);
        var sb = roleScoreForIndex(b);
        if (sa !== sb) return sa - sb;
        return a - b; // Keep original relative order on ties
      });
      var orderChanged = sortedOrder.some(function (val, pos) { return val !== recommendedPackOrder[pos]; });
      if (orderChanged) {
        recommendedPackOrder = sortedOrder;
        recommendedOrderReason = "Places focused UI, item, and animation overrides above broad base packs so nothing gets buried.";
      } else {
        recommendedPackOrder = null;
      }
    } else {
      recommendedPackOrder = null;
    }

    // Compatibility Health Score (0-100) + Plain-English Smart Insights
    var score = 100;
    if (hasMajorScriptMismatch) score -= 22;
    score -= Math.min(20, brokenJsonFiles.length * 6);
    score -= Math.min(12, Math.floor(missingReferences.length / 2));
    if (totalUncompressed > 80 * 1024 * 1024) score -= 6;
    if (idConflicts.length > 0) score -= Math.min(6, idConflicts.length);
    if (fileConflicts.length > 4) score -= Math.min(8, Math.floor((fileConflicts.length - 4) / 2));
    if (hasMinorScriptDifference) score -= 3;
    score = Math.max(25, Math.min(100, score));

    var smartInsights = [];
    if (sharedRegistriesTouched.has("BP:functions/tick.json")) {
      smartInsights.push("Detected tick.json command loops — MCForge merges all values so every mod keeps running.");
    }
    if (atlasCollisions > 0) {
      smartInsights.push(atlasCollisions + " texture atlas icon name clash" + (atlasCollisions === 1 ? "" : "es") + " detected — custom mod icons auto-separate across BP & RP.");
    }
    if (scriptPacks.length >= 2) {
      smartInsights.push("Fault-tolerant script loader enabled — if one mod script throws an error, other mods still load.");
    }
    if (playerJsonOwners.length > 1) {
      smartInsights.push("Player animation split ready — your picked winner controls walk/jump while other custom skills stay active.");
    }
    if (hasAnyCraftingCatalog) {
      smartInsights.push("Creative inventory '+' groups will be merged losslessly so items stay inside their proper tabs.");
    }
    if (autoDedupCount > 0) {
      smartInsights.push(autoDedupCount + " byte-identical duplicate file" + (autoDedupCount === 1 ? "" : "s") + " cleaned automatically.");
    }
    if (missingScriptDepsSet.size > 0) {
      smartInsights.push(missingScriptDepsSet.size + " undeclared @minecraft/* script module" + (missingScriptDepsSet.size === 1 ? "" : "s") + " found — Auto-Fix will declare them in manifest.json.");
    }
    if (legacyScriptFilesCount > 0) {
      smartInsights.push(legacyScriptFilesCount + " legacy script file" + (legacyScriptFilesCount === 1 ? "" : "s") + " found — Auto-Fix upgrades deprecated imports & events.");
    }
    if (soundDefsPathsToRepair > 0) {
      smartInsights.push(soundDefsPathsToRepair + " silent-audio path issue" + (soundDefsPathsToRepair === 1 ? "" : "s") + " found in sound_definitions.json — Auto-Fix strips illegal extensions.");
    }
    if (jsoncFixFiles.length > 0) {
      smartInsights.push(jsoncFixFiles.length + " commented JSONC file" + (jsoncFixFiles.length === 1 ? "" : "s") + " will be repaired cleanly.");
    }
    if (recommendedPackOrder && recommendedOrderReason) {
      smartInsights.push("Smart Load Order available — tap 'Apply Smart Order' to optimize layer priority.");
    }
    if (smartInsights.length === 0) {
      smartInsights.push("Clean pack combination — zero blocking overlaps detected.");
    }
    smartInsights = smartInsights.slice(0, 6);

    var allWarnings = globalWarnings
      .concat(brokenJsonFiles.map(function (x) { return "Broken JSON: " + x; }))
      .concat(missingReferences)
      .concat(scriptWarnings);

    if (totalUncompressed > 80 * 1024 * 1024) {
      allWarnings.unshift("Combined unpacked size is ~" + Math.round(totalUncompressed / (1024 * 1024)) + " MB (>80 MB WebView memory advisory). Streaming mode is active.");
    }

    if (onProgress) onProgress(100, "Pre-flight scan complete.");

    // Release binary payloads immediately after read-only analysis
    for (var relIdx = 0; relIdx < allSubpacks.length; relIdx++) {
      allSubpacks[relIdx].files.clear();
    }

    return {
      packs: packSummaries,
      bundleScenario: bundleScenario,
      compatibilityScore: score,
      smartInsights: smartInsights,
      recommendedPackOrder: recommendedPackOrder,
      recommendedOrderReason: recommendedOrderReason,
      totalCompressedBytes: totalCompressed,
      totalUncompressedBytes: totalUncompressed,
      highestEngineVersion: highestEngineVersion,
      autoDedupedCount: autoDedupCount,
      fileConflicts: fileConflicts,
      idConflicts: idConflicts,
      scriptAnalysis: {
        scriptPackCount: scriptPacks.length,
        packs: scriptPacks,
        hasMajorMismatch: hasMajorScriptMismatch,
        hasMinorDifference: hasMinorScriptDifference,
        warnings: scriptWarnings
      },
      plannedFixes: plannedFixes,
      warnings: allWarnings,
      compatibleCount: packSummaries.filter(function (p) { return p.subpackCount > 0; }).length,
      autoFixableCount: plannedFixes.length,
      needsChoiceCount: fileConflicts.length + idConflicts.length + (hasMajorScriptMismatch ? 1 : 0)
    };
  }

  /**
   * Executes the Industrial Deep Merge using the confirmed rules & streams output chunks directly.
   */
  async function executeMerge(packDescriptors, loadBufferFn, config, onProgress, onChunkBase64) {
    if (!JSZipRef) throw new Error("JSZip library is not loaded.");
    var orderedIndices = Array.isArray(config.packOrder) && config.packOrder.length === packDescriptors.length
      ? config.packOrder.slice()
      : packDescriptors.map(function (_, idx) { return idx; });

    var enabledFixes = new Set(Array.isArray(config.enabledFixIds) ? config.enabledFixIds : []);
    var fileResolutions = config.fileResolutions || {};
    var idResolutions = config.idResolutions || {};
    var packKeptOptionsMap = config.packKeptOptions || {};
    var scriptResolution = config.scriptResolution || "ISOLATE_BARREL";
    var targetEngineVersion = normalizeVersionTuple(config.targetEngineVersion || [1, 20, 80]);

    function getKeptOptionsSetForPack(packIndex) {
      var list = packKeptOptionsMap[String(packIndex)];
      if (Array.isArray(list)) {
        return new Set(list);
      }
      return new Set(ALL_PACK_OPTIONS);
    }

    var priorityRankByPackIndex = new Map();
    for (var rank = 0; rank < orderedIndices.length; rank++) {
      priorityRankByPackIndex.set(orderedIndices[rank], rank);
    }

    if (onProgress) onProgress(5, "Unpacking prioritized add-on archives...");

    var allSubpacks = [];
    for (var p = 0; p < orderedIndices.length; p++) {
      var origIdx = orderedIndices[p];
      var desc = packDescriptors[origIdx];
      var pct = 5 + Math.round((p / orderedIndices.length) * 30);
      if (onProgress) onProgress(pct, "Loading " + desc.name + "...");
      var buf = await loadBufferFn(desc, origIdx);
      var extracted = await extractSubpacksFromBuffer(buf, desc, origIdx);
      buf = null;
      if (extracted.warnings.length > 0) {
        desc._extractedWarnings = extracted.warnings;
      }
      for (var s = 0; s < extracted.subpacks.length; s++) {
        allSubpacks.push(extracted.subpacks[s]);
      }
    }

    var mergePackContext = collectPackCustomContext(allSubpacks);

    var bpSubpacks = allSubpacks.filter(function (s) { return s.type === "BP"; });
    var rpSubpacks = allSubpacks.filter(function (s) { return s.type === "RP"; });

    var outZip = new JSZipRef();
    var writtenPaths = new Set();

    function safeAddToZip(fullZipPath, content) {
      var clean = normalizePath(fullZipPath);
      var key = clean.toLowerCase();
      if (writtenPaths.has(key)) return false;
      writtenPaths.add(key);
      outZip.file(clean, content);
      return true;
    }

    var report = {
      packsMerged: orderedIndices.length,
      mergedJsonCount: 0,
      deepMergedRegistries: [],
      textureWinnersChosen: 0,
      soundWinnersChosen: 0,
      idWinnersChosen: 0,
      renamedConflictsCount: 0,
      skippedConflictsCount: 0,
      autoDedupedCount: 0,
      appliedAutoFixes: Array.from(enabledFixes),
      warnings: [],
      scriptBarrelGenerated: false,
      scriptIsolationMode: "NONE",
      tickFunctionsMerged: 0,
      atlasIconsSeparated: 0,
      mcfunctionsPatched: 0,
      healedScriptDeps: [],
      legacyScriptsModernized: 0,
      recipesDeduplicated: 0,
      soundDefsRepaired: 0,
      uiDefsRepaired: 0,
      jsoncSanitizedCount: 0,
      hasBehaviorPack: bpSubpacks.length > 0,
      hasResourcePack: rpSubpacks.length > 0
    };

    for (var wp = 0; wp < orderedIndices.length; wp++) {
      var wDesc = packDescriptors[orderedIndices[wp]];
      if (Array.isArray(wDesc._extractedWarnings)) {
        for (var wpi = 0; wpi < wDesc._extractedWarnings.length; wpi++) {
          report.warnings.push(wDesc._extractedWarnings[wpi]);
        }
        delete wDesc._extractedWarnings;
      }
    }
    for (var us = 0; us < allSubpacks.length; us++) {
      if (allSubpacks[us].type === "UNKNOWN") {
        report.warnings.push("Skipped unsupported or empty manifest in '" + allSubpacks[us].packName + "'.");
      }
    }

    var globalAssetRenames = []; // { scope, fromLower, fromNoExtLower, toRelPath, toNoExt }
    var globalIdRenames = [];    // { fromId, toId }

    function mergeScope(subpacks, scopeName, rootFolderName) {
      if (subpacks.length === 0) return null;

      var blocksJson = null;
      var itemTextureJson = null;
      var terrainTextureJson = null;
      var itemTextureSlices = [];    // { packIndex, value }
      var terrainTextureSlices = []; // { packIndex, value }
      var flipbookJson = null;
      var soundsJson = null;
      var soundDefsJson = null;
      var soundDefsSlices = []; // { packIndex, value }
      var craftingCatalogSlices = [];
      var craftingCatalogJson = null;
      var biomesClientJson = null;
      var uiDefsJson = null;
      var globalVarsJson = null;
      var languagesSet = new Set();
      var langMaps = new Map(); // lowerPath -> { relPath, map: Map<key, val> }
      var langEntriesByPack = new Map(); // packIndex -> Map<key, val>
      var packIconBytes = null;
      var mergedCapabilities = new Set();
      var combinedScriptDeps = new Map(); // module_name -> best version
      var barrelImports = [];
      var nonRegistryPathGroups = new Map(); // lowerPath -> [{ subpack, fileObj }]
      var deferredJsonFiles = []; // { zipPath, parsedValue, needsWrite }
      var deferredMcfunctionFiles = []; // { packIndex, zipPath, text, rawBytes }
      var blocksSlices = [];
      var tickJsonValues = [];
      var texturesListEntries = [];
      var soundsSlices = [];
      var biomesClientSlices = [];
      var globalVarsSlices = [];
      var seenIdsByConflictKey = new Set();

      // Build case-sensitivity lookup map for RP/BP
      var actualCaseLookup = new Map();
      for (var sc = 0; sc < subpacks.length; sc++) {
        subpacks[sc].files.forEach(function (fo) {
          if (!actualCaseLookup.has(fo.lowerPath)) {
            actualCaseLookup.set(fo.lowerPath, fo.relPath);
          }
        });
      }

      for (var i = 0; i < subpacks.length; i++) {
        var sp = subpacks[i];
        if (!packIconBytes) {
          var ico = sp.files.get("pack_icon.png") || findCaseInsensitiveFile(sp.files, "pack_icon.png");
          if (ico) packIconBytes = ico.bytes;
        }
        for (var c = 0; c < sp.capabilities.length; c++) {
          mergedCapabilities.add(sp.capabilities[c]);
        }

        var spKeptSet = getKeptOptionsSetForPack(sp.packIndex);

        // Script handling per pack (BP only): honors SCRIPT, PLAYER_ABILITY_SCRIPT, and object-only MOD_OBJECTS protection
        if (scopeName === "BP" && scriptResolution !== "SKIP_SCRIPTS") {
          var keepGlobalPackScripts = spKeptSet.has("SCRIPT");
          if (scriptResolution.indexOf("KEEP_PACK:") === 0) {
            var keepIdx = parseInt(scriptResolution.slice("KEEP_PACK:".length), 10);
            if (sp.packIndex !== keepIdx) keepGlobalPackScripts = false;
          }
          var keepAbilityScripts = spKeptSet.has("PLAYER_ABILITY_SCRIPT");
          var keepObjectOnlyScripts = spKeptSet.has("MOD_OBJECTS");

          var allPackScriptFiles = [];
          var scriptByLower = new Map();
          var scriptClassByLower = new Map();
          var nsSetForExec = mergePackContext.customNamespacesByPack.get(sp.packIndex);

          sp.files.forEach(function (f) {
            if (f.lowerPath.indexOf("scripts/") === 0) {
              allPackScriptFiles.push(f);
              scriptByLower.set(f.lowerPath, f);
              if (f.lowerPath.endsWith(".js") || f.lowerPath.endsWith(".mjs")) {
                scriptClassByLower.set(f.lowerPath, classifyScriptFile(decodeFileText(f), f.relPath, nsSetForExec));
              } else {
                scriptClassByLower.set(f.lowerPath, "SHARED_HELPER");
              }
            }
          });

          if (allPackScriptFiles.length > 0) {
            var keptScriptSet = new Set();
            var primaryKeptEntries = [];
            for (var sf = 0; sf < allPackScriptFiles.length; sf++) {
              var sFile = allPackScriptFiles[sf];
              var sCls = scriptClassByLower.get(sFile.lowerPath) || "SCRIPT";
              var shouldKeep = (
                (sCls === "SCRIPT" && keepGlobalPackScripts) ||
                (sCls === "PLAYER_ABILITY_SCRIPT" && keepAbilityScripts) ||
                (sCls === "OBJECT_ONLY_SCRIPT" && keepObjectOnlyScripts)
              );
              if (shouldKeep) {
                keptScriptSet.add(sFile.lowerPath);
                if (sFile.lowerPath.endsWith(".js") || sFile.lowerPath.endsWith(".mjs")) {
                  primaryKeptEntries.push(sFile);
                }
              }
            }

            // Pull in transitively imported SHARED_HELPER modules (never pull stripped mob/global scripts back in!)
            var importQueue = Array.from(keptScriptSet);
            var droppedImportInEntry = false;
            var entryLower = sp.scriptEntry ? normalizePath(sp.scriptEntry).toLowerCase() : null;
            while (importQueue.length > 0) {
              var curLower = importQueue.pop();
              var curFile = scriptByLower.get(curLower);
              if (!curFile || !(curLower.endsWith(".js") || curLower.endsWith(".mjs"))) continue;
              var curImports = extractScriptImports(decodeFileText(curFile));
              for (var ci = 0; ci < curImports.length; ci++) {
                var targetLower = resolveRelativeScriptPath(curFile.relPath, curImports[ci]);
                if (!targetLower || !scriptByLower.has(targetLower)) continue;
                if (keptScriptSet.has(targetLower)) continue;
                var targetCls = scriptClassByLower.get(targetLower);
                if (targetCls === "SHARED_HELPER") {
                  keptScriptSet.add(targetLower);
                  importQueue.push(targetLower);
                } else if (curLower === entryLower) {
                  droppedImportInEntry = true;
                }
              }
            }

            if (keptScriptSet.size > 0) {
              mergedCapabilities.add("script_eval");
              for (var sd = 0; sd < sp.scriptDeps.length; sd++) {
                var dep = sp.scriptDeps[sd];
                var prevVer = combinedScriptDeps.get(dep.moduleName);
                if (!prevVer) {
                  combinedScriptDeps.set(dep.moduleName, dep.version);
                } else {
                  var pNew = parseSemverString(dep.version);
                  var pOld = parseSemverString(prevVer);
                  if (pNew && pOld && compareVersions([pNew.major, pNew.minor, pNew.patch], [pOld.major, pOld.minor, pOld.patch]) > 0) {
                    combinedScriptDeps.set(dep.moduleName, dep.version);
                  }
                }
              }

              var useIsolate = enabledFixes.has("SCRIPT_ISOLATE_BARREL") || scriptResolution === "ISOLATE_BARREL";
              var autoHealScriptDeps = enabledFixes.has("SCRIPT_AUTO_DEPS_HEAL");
              var autoModernizeScripts = enabledFixes.has("SCRIPT_API_MODERNIZE");
              keptScriptSet.forEach(function (kLower) {
                var scriptFile = scriptByLower.get(kLower);
                var relInsideScripts = scriptFile.relPath.replace(/^scripts\//i, "");
                var destScriptPath = useIsolate
                  ? (rootFolderName + "/scripts/" + sp.slug + "/" + relInsideScripts)
                  : (rootFolderName + "/scripts/" + relInsideScripts);
                var scriptBytesToWrite = scriptFile.bytes;
                if (kLower.endsWith(".js") || kLower.endsWith(".mjs")) {
                  var scriptText = decodeFileText(scriptFile);
                  if (autoModernizeScripts) {
                    var modRes = modernizeLegacyScriptCode(scriptText);
                    if (modRes.changed) {
                      scriptText = modRes.code;
                      scriptBytesToWrite = encodeTextUtf8(scriptText);
                      report.legacyScriptsModernized++;
                    }
                  }
                  if (autoHealScriptDeps) {
                    var scannedImports = extractScriptImports(scriptText);
                    for (var si2 = 0; si2 < scannedImports.length; si2++) {
                      var modSpec = scannedImports[si2];
                      if (modSpec.indexOf("@minecraft/") === 0 && !combinedScriptDeps.has(modSpec)) {
                        var healedVer = defaultVersionForMinecraftModule(modSpec);
                        combinedScriptDeps.set(modSpec, healedVer);
                        report.healedScriptDeps.push(modSpec + "@" + healedVer);
                      }
                    }
                  }
                }
                safeAddToZip(destScriptPath, scriptBytesToWrite);
              });

              var entryCanBeUsed = !!(entryLower && keptScriptSet.has(entryLower) && !droppedImportInEntry);
              if (entryCanBeUsed) {
                var chosenEntry = sp.scriptEntry;
                barrelImports.push(
                  useIsolate
                    ? rewriteScriptImportForBarrel(sp.slug, chosenEntry)
                    : ("./" + normalizePath(chosenEntry).replace(/^scripts\//i, ""))
                );
              } else {
                // Entry was stripped or referenced a stripped mob/global module — load each kept ability/object script directly
                for (var pe = 0; pe < primaryKeptEntries.length; pe++) {
                  var pEntry = primaryKeptEntries[pe];
                  var peImports = extractScriptImports(decodeFileText(pEntry));
                  var hasMissingDep = peImports.some(function (spec) {
                    var tLow = resolveRelativeScriptPath(pEntry.relPath, spec);
                    return tLow && scriptByLower.has(tLow) && !keptScriptSet.has(tLow);
                  });
                  if (!hasMissingDep) {
                    barrelImports.push(
                      useIsolate
                        ? rewriteScriptImportForBarrel(sp.slug, pEntry.relPath)
                        : ("./" + normalizePath(pEntry.relPath).replace(/^scripts\//i, ""))
                    );
                  }
                }
              }
            }
          }
        }

        // Partition non-script files into Shared Registries vs Regular Files, honoring per-pack keptOptions
        sp.files.forEach(function (fileObj) {
          var lp = fileObj.lowerPath;
          if (lp === "manifest.json" || lp === "pack_icon.png" || lp.indexOf("scripts/") === 0) return;

          var useDeepReg = enabledFixes.has("DEEP_MERGE_REGISTRIES");
          var useCatalogMerge = enabledFixes.has("CRAFTING_CATALOG_MERGE") || useDeepReg;

          if (useCatalogMerge && lp === "item_catalog/crafting_item_catalog.json") {
            if (!spKeptSet.has("MOD_OBJECTS")) return;
            var catParsed = tryParseJsonc(decodeFileText(fileObj));
            if (catParsed.ok && catParsed.value) {
              craftingCatalogSlices.push({ packIndex: sp.packIndex, value: catParsed.value });
              report.mergedJsonCount++;
              report.deepMergedRegistries.push(fileObj.relPath);
            }
            return;
          }

          if (useDeepReg && lp === "texts/languages.json") {
            var langListParsed = tryParseJsonc(decodeFileText(fileObj));
            if (langListParsed.ok && Array.isArray(langListParsed.value)) {
              langListParsed.value.forEach(function (lc) { languagesSet.add(String(lc)); });
              report.mergedJsonCount++;
              report.deepMergedRegistries.push(fileObj.relPath);
            }
            return;
          }

          if (useDeepReg && lp.indexOf("texts/") === 0 && lp.endsWith(".lang")) {
            if (!langMaps.has(lp)) {
              langMaps.set(lp, { lowerPath: lp, relPath: fileObj.relPath, map: new Map() });
            }
            var langBucket = langMaps.get(lp);
            var parsedLang = parseLangLines(decodeFileText(fileObj));
            var langStoreKey = lp + "::" + sp.packIndex;
            if (!langEntriesByPack.has(langStoreKey)) {
              langEntriesByPack.set(langStoreKey, new Map());
            }
            var packLangStore = langEntriesByPack.get(langStoreKey);
            parsedLang.forEach(function (v, k) {
              packLangStore.set(k, v);
              if (!langBucket.map.has(k)) {
                langBucket.map.set(k, v);
              }
            });
            report.deepMergedRegistries.push(langBucket.relPath);
            return;
          }

          if (useDeepReg && SHARED_REGISTRY_FILES.has(lp)) {
            var parsedReg = tryParseJsonc(decodeFileText(fileObj));
            if (!parsedReg.ok || !parsedReg.value || typeof parsedReg.value !== "object") {
              report.warnings.push("Skipped corrupt registry JSON: " + sp.packName + " → " + fileObj.relPath);
              return;
            }
            var filteredReg = filterRegistryObjectByOptions(lp, parsedReg.value, sp, spKeptSet, mergePackContext);
            if (!filteredReg) {
              return;
            }
            report.mergedJsonCount++;
            report.deepMergedRegistries.push(fileObj.relPath);
            if (lp === "blocks.json") {
              blocksSlices.push({ packIndex: sp.packIndex, value: filteredReg });
            } else if (lp === "textures/item_texture.json") {
              itemTextureSlices.push({ packIndex: sp.packIndex, value: filteredReg });
            } else if (lp === "textures/terrain_texture.json") {
              terrainTextureSlices.push({ packIndex: sp.packIndex, value: filteredReg });
            } else if (lp === "textures/flipbook_textures.json") {
              var prevArr = Array.isArray(flipbookJson) ? flipbookJson : [];
              var nextArr = Array.isArray(filteredReg) ? filteredReg : [];
              var seenTiles = new Set(prevArr.map(function (x) { return (x && x.atlas_tile) || JSON.stringify(x); }));
              for (var fi = 0; fi < nextArr.length; fi++) {
                var tileKey = (nextArr[fi] && nextArr[fi].atlas_tile) || JSON.stringify(nextArr[fi]);
                if (!seenTiles.has(tileKey)) {
                  prevArr.push(nextArr[fi]);
                  seenTiles.add(tileKey);
                }
              }
              flipbookJson = prevArr;
            } else if (lp === "sounds.json") {
              soundsSlices.push({ packIndex: sp.packIndex, value: filteredReg });
            } else if (lp === "sounds/sound_definitions.json") {
              soundDefsSlices.push({ packIndex: sp.packIndex, value: filteredReg });
            } else if (lp === "biomes_client.json") {
              biomesClientSlices.push(filteredReg);
            } else if (lp === "ui/_ui_defs.json") {
              var prevDefs = (uiDefsJson && Array.isArray(uiDefsJson.ui_defs)) ? uiDefsJson.ui_defs : [];
              var nextDefs = Array.isArray(filteredReg.ui_defs) ? filteredReg.ui_defs : [];
              uiDefsJson = { ui_defs: Array.from(new Set(prevDefs.concat(nextDefs))) };
            } else if (lp === "ui/_global_variables.json") {
              globalVarsSlices.push(filteredReg);
            } else if (lp === "functions/tick.json") {
              if (Array.isArray(filteredReg.values)) {
                for (var tvi = 0; tvi < filteredReg.values.length; tvi++) {
                  if (typeof filteredReg.values[tvi] === "string") {
                    tickJsonValues.push(filteredReg.values[tvi]);
                  }
                }
              }
            } else if (lp === "textures/textures_list.json") {
              if (Array.isArray(filteredReg)) {
                for (var tli = 0; tli < filteredReg.length; tli++) {
                  if (typeof filteredReg[tli] === "string") {
                    texturesListEntries.push({ packIndex: sp.packIndex, path: filteredReg[tli] });
                  }
                }
              }
            }
            return;
          }

          var fileLayer = classifyFileLayer(spkForLayer(sp), fileObj, mergePackContext);
          if (lp.indexOf("texts/") !== 0 && !spKeptSet.has(fileLayer)) {
            return;
          }

          if (!nonRegistryPathGroups.has(lp)) nonRegistryPathGroups.set(lp, []);
          nonRegistryPathGroups.get(lp).push({ subpack: sp, fileObj: fileObj });
        });
      }

      function spkForLayer(subp) {
        return subp;
      }

      // Merge collected registry slices from lowest priority -> highest priority so Priority #1 wins conflicts
      if (craftingCatalogSlices.length > 0) {
        if (compareVersions(targetEngineVersion, [1, 21, 60]) < 0 && enabledFixes.has("ENGINE_VERSION_ALIGN")) {
          targetEngineVersion = [1, 21, 60];
        }
      }
      for (var bcs = biomesClientSlices.length - 1; bcs >= 0; bcs--) {
        biomesClientJson = deepMergeObjects(biomesClientJson || {}, biomesClientSlices[bcs]);
      }
      for (var gvs = globalVarsSlices.length - 1; gvs >= 0; gvs--) {
        globalVarsJson = deepMergeObjects(globalVarsJson || {}, globalVarsSlices[gvs]);
      }

      function processSingleEntry(single, lp) {
        if (lp.endsWith(".json")) {
          var pSingle = tryParseJsonc(decodeFileText(single.fileObj));
          if (pSingle.ok) {
            var exSingle = extractBedrockIdentifier(pSingle.value, single.fileObj.relPath);
            var idWasRenamed = false;
            if (exSingle && exSingle.id) {
              var idConflictKey = scopeName + "::" + exSingle.kind + "::" + exSingle.id.toLowerCase();
              var idChoice = idResolutions[idConflictKey];
              var shouldAutoPrefixRecipe = (
                exSingle.kind === "recipe" &&
                enabledFixes.has("RECIPE_IDENTIFIER_DEDUPE") &&
                !(idChoice && idChoice.indexOf("PACK:") === 0)
              );
              if (idChoice === "AUTO_PREFIX" || shouldAutoPrefixRecipe) {
                if (!seenIdsByConflictKey.has(idConflictKey)) {
                  seenIdsByConflictKey.add(idConflictKey);
                } else {
                  var renamedId = applyIdPrefix(exSingle.id, single.subpack.nsPrefix);
                  if (renamedId !== exSingle.id) {
                    rewriteIdentifierInParsedJson(pSingle.value, exSingle, renamedId);
                    idWasRenamed = true;
                    if (exSingle.kind === "recipe") {
                      report.recipesDeduplicated++;
                    } else {
                      globalIdRenames.push({ packIndex: single.subpack.packIndex, fromId: exSingle.id, toId: renamedId });
                      report.idWinnersChosen++;
                    }
                  }
                }
              }
            }
            if (pSingle.wasSanitized) {
              report.jsoncSanitizedCount++;
            }
            report.mergedJsonCount++;
            if (idWasRenamed || isCrossPropagatableJsonPath(lp) || pSingle.wasSanitized) {
              deferredJsonFiles.push({
                packIndex: single.subpack.packIndex,
                zipPath: rootFolderName + "/" + single.fileObj.relPath,
                parsedValue: pSingle.value,
                alwaysRewrite: pSingle.wasSanitized || idWasRenamed,
                rawBytes: single.fileObj.bytes
              });
              return;
            }
          } else {
            report.warnings.push("Preserved malformed JSON as raw bytes: " + single.subpack.packName + " → " + single.fileObj.relPath);
          }
        } else if (lp.indexOf("functions/") === 0 && lp.endsWith(".mcfunction")) {
          deferredMcfunctionFiles.push({
            packIndex: single.subpack.packIndex,
            zipPath: rootFolderName + "/" + single.fileObj.relPath,
            text: decodeFileText(single.fileObj),
            rawBytes: single.fileObj.bytes
          });
          return;
        }
        safeAddToZip(rootFolderName + "/" + single.fileObj.relPath, single.fileObj.bytes);
      }

      // Resolve non-registry paths using Conflict Center & Make Compatible rules
      nonRegistryPathGroups.forEach(function (entries, lp) {
        if (entries.length === 1) {
          processSingleEntry(entries[0], lp);
          return;
        }

        // Deduplicate multiple entries by packIndex
        var byPack = new Map();
        for (var e = 0; e < entries.length; e++) {
          if (!byPack.has(entries[e].subpack.packIndex)) {
            byPack.set(entries[e].subpack.packIndex, entries[e]);
          }
        }
        var unique = Array.from(byPack.values());
        if (unique.length === 1) {
          processSingleEntry(unique[0], lp);
          return;
        }

        // Byte-identical auto-dedup
        var sig0 = unique[0].fileObj.size + ":" + unique[0].fileObj.crc32;
        if (unique.every(function (u) { return (u.fileObj.size + ":" + u.fileObj.crc32) === sig0; })) {
          report.autoDedupedCount += (unique.length - 1);
          safeAddToZip(rootFolderName + "/" + unique[0].fileObj.relPath, unique[0].fileObj.bytes);
          return;
        }

        // Vanilla / player.json / player.entity.json split merge:
        // Picked winner owns base walking/jumping/idle; other kept mods' custom ability/skill animations stay preserved!
        var conflictId = scopeName + "::" + lp;
        var chosenAction = fileResolutions[conflictId];

        if (chosenAction !== "SKIP" && chosenAction !== "KEEP_ALL_RENAMED" && isVanillaOverridePath(lp) && enabledFixes.has("PLAYER_VANILLA_MERGE")) {
          var winnerEntry = unique[0];
          if (chosenAction && chosenAction.indexOf("PACK:") === 0) {
            var pWinIdx = parseInt(chosenAction.slice("PACK:".length), 10);
            var pWinMatch = unique.find(function (u) { return u.subpack.packIndex === pWinIdx; });
            if (pWinMatch) winnerEntry = pWinMatch;
          }
          var parsedWinner = tryParseJsonc(decodeFileText(winnerEntry.fileObj));
          if (parsedWinner.ok && parsedWinner.value) {
            var accum = parsedWinner.value;
            for (var pi = 0; pi < unique.length; pi++) {
              if (unique[pi].subpack.packIndex === winnerEntry.subpack.packIndex) continue;
              var parsedOverlay = tryParseJsonc(decodeFileText(unique[pi].fileObj));
              if (parsedOverlay.ok && parsedOverlay.value) {
                var ovNsSet = mergePackContext.customNamespacesByPack.get(unique[pi].subpack.packIndex);
                accum = mergePlayerEntityJson(accum, parsedOverlay.value, ovNsSet);
              }
            }
            safeAddToZip(rootFolderName + "/" + winnerEntry.fileObj.relPath, encodeTextUtf8(JSON.stringify(accum, null, 2)));
            report.mergedJsonCount++;
            return;
          }
        }

        if (chosenAction === "SKIP") {
          report.skippedConflictsCount++;
          return;
        }

        // Resolve identifier conflict AUTO_PREFIX before KEEP_ALL_RENAMED so overlapping definitions never keep duplicate IDs
        var winner = unique[0];
        var matchedPackWinner = false;
        if (chosenAction && chosenAction.indexOf("PACK:") === 0) {
          var winIdx = parseInt(chosenAction.slice("PACK:".length), 10);
          var matched = unique.find(function (u) { return u.subpack.packIndex === winIdx; });
          if (matched) {
            winner = matched;
            matchedPackWinner = true;
          }
        }

        if (lp.endsWith(".json")) {
          var pWin = tryParseJsonc(decodeFileText(winner.fileObj));
          if (pWin.ok && pWin.value) {
            var exWin = extractBedrockIdentifier(pWin.value, winner.fileObj.relPath);
            if (exWin && exWin.id) {
              var idk = scopeName + "::" + exWin.kind + "::" + exWin.id.toLowerCase();
              if (idResolutions[idk] === "AUTO_PREFIX") {
                seenIdsByConflictKey.add(idk);
                report.idWinnersChosen++;
                if (chosenAction === "KEEP_ALL_RENAMED") {
                  report.renamedConflictsCount++;
                }
                for (var ai = 0; ai < unique.length; ai++) {
                  var uItem = unique[ai];
                  var pItem = tryParseJsonc(decodeFileText(uItem.fileObj));
                  if (pItem.ok && pItem.value) {
                    report.mergedJsonCount++;
                    var exItem = extractBedrockIdentifier(pItem.value, uItem.fileObj.relPath);
                    if (exItem && exItem.id) {
                      var prefixed = ai === 0 ? exItem.id : applyIdPrefix(exItem.id, uItem.subpack.nsPrefix);
                      if (ai > 0) {
                        rewriteIdentifierInParsedJson(pItem.value, exItem, prefixed);
                        if (exItem.kind === "recipe") {
                          report.recipesDeduplicated++;
                        } else {
                          globalIdRenames.push({ packIndex: uItem.subpack.packIndex, fromId: exItem.id, toId: prefixed });
                        }
                      }
                      var slashP = uItem.fileObj.relPath.lastIndexOf("/");
                      var dP = slashP >= 0 ? uItem.fileObj.relPath.slice(0, slashP + 1) : "";
                      var fP = slashP >= 0 ? uItem.fileObj.relPath.slice(slashP + 1) : uItem.fileObj.relPath;
                      var outRel = ai === 0 ? uItem.fileObj.relPath : (dP + uItem.subpack.nsPrefix + "_" + fP);
                      if (ai > 0 && outRel !== uItem.fileObj.relPath) {
                        globalAssetRenames.push({
                          scope: scopeName,
                          packIndex: uItem.subpack.packIndex,
                          fromRel: uItem.fileObj.relPath,
                          toRel: outRel
                        });
                      }
                      deferredJsonFiles.push({
                        packIndex: uItem.subpack.packIndex,
                        zipPath: rootFolderName + "/" + outRel,
                        parsedValue: pItem.value,
                        alwaysRewrite: true,
                        rawBytes: uItem.fileObj.bytes
                      });
                    } else {
                      safeAddToZip(rootFolderName + "/" + uItem.fileObj.relPath, uItem.fileObj.bytes);
                    }
                  }
                }
                return;
              } else if (idResolutions[idk] && idResolutions[idk].indexOf("PACK:") === 0) {
                var idWinIdx = parseInt(idResolutions[idk].slice("PACK:".length), 10);
                var idMatch = unique.find(function (u) { return u.subpack.packIndex === idWinIdx; });
                if (idMatch) {
                  winner = idMatch;
                  report.idWinnersChosen++;
                }
              }
            }
          }
        }

        if (chosenAction === "KEEP_ALL_RENAMED") {
          report.renamedConflictsCount++;
          // Winner (highest priority = index 0) keeps original path; others get prefixed path & recorded for relinking
          for (var r = 0; r < unique.length; r++) {
            var item = unique[r];
            var relPath = item.fileObj.relPath;
            var outPathRel = relPath;
            if (r > 0) {
              var slashIdx = relPath.lastIndexOf("/");
              var dirPart = slashIdx >= 0 ? relPath.slice(0, slashIdx + 1) : "";
              var baseFile = slashIdx >= 0 ? relPath.slice(slashIdx + 1) : relPath;
              outPathRel = dirPart + item.subpack.nsPrefix + "_" + baseFile;
              globalAssetRenames.push({
                scope: scopeName,
                packIndex: item.subpack.packIndex,
                fromRel: relPath,
                toRel: outPathRel
              });
            }
            if (lp.endsWith(".json")) {
              var pKeep = tryParseJsonc(decodeFileText(item.fileObj));
              if (pKeep.ok) {
                if (pKeep.wasSanitized) report.jsoncSanitizedCount++;
                report.mergedJsonCount++;
                deferredJsonFiles.push({
                  packIndex: item.subpack.packIndex,
                  zipPath: rootFolderName + "/" + outPathRel,
                  parsedValue: pKeep.value,
                  alwaysRewrite: pKeep.wasSanitized,
                  rawBytes: item.fileObj.bytes
                });
                continue;
              }
            } else if (lp.indexOf("functions/") === 0 && lp.endsWith(".mcfunction")) {
              deferredMcfunctionFiles.push({
                packIndex: item.subpack.packIndex,
                zipPath: rootFolderName + "/" + outPathRel,
                text: decodeFileText(item.fileObj),
                rawBytes: item.fileObj.bytes
              });
              continue;
            }
            safeAddToZip(rootFolderName + "/" + outPathRel, item.fileObj.bytes);
          }
          return;
        }

        if (matchedPackWinner) {
          if (lp.indexOf("sounds/") === 0) {
            report.soundWinnersChosen = (report.soundWinnersChosen || 0) + 1;
          } else {
            report.textureWinnersChosen++;
          }
        }
        if (lp.endsWith(".json")) {
          var pWinner = tryParseJsonc(decodeFileText(winner.fileObj));
          if (pWinner.ok) {
            if (pWinner.wasSanitized) report.jsoncSanitizedCount++;
            report.mergedJsonCount++;
            if (isCrossPropagatableJsonPath(lp) || pWinner.wasSanitized) {
              deferredJsonFiles.push({
                packIndex: winner.subpack.packIndex,
                zipPath: rootFolderName + "/" + winner.fileObj.relPath,
                parsedValue: pWinner.value,
                alwaysRewrite: pWinner.wasSanitized,
                rawBytes: winner.fileObj.bytes
              });
              return;
            }
          }
        }
        safeAddToZip(rootFolderName + "/" + winner.fileObj.relPath, winner.fileObj.bytes);
      });

      // Relink texture atlases per owning packIndex from lowest priority -> highest priority so Priority #1 wins collisions.
      // Custom mod shortnames separated by Mark-II Atlas Shield are renamed before merging so mods never steal each other's icons.
      if (itemTextureSlices.length > 0) {
        itemTextureJson = { resource_pack_name: "vanilla", texture_name: "atlas.items", texture_data: {} };
        for (var its = itemTextureSlices.length - 1; its >= 0; its--) {
          var slice = itemTextureSlices[its];
          var itemAtlasSliceVal = slice.value;
          if (enabledFixes.has("ID_PREFIX_PROPAGATE")) {
            var itemAtlasMap = buildAtlasRenameMapForPack(globalAtlasShortnameRenames, slice.packIndex, "item");
            if (itemAtlasMap && itemAtlasSliceVal && itemAtlasSliceVal.texture_data) {
              var nextItemTd = {};
              Object.keys(itemAtlasSliceVal.texture_data).forEach(function (ak) {
                var targetAk = Object.prototype.hasOwnProperty.call(itemAtlasMap, ak) ? itemAtlasMap[ak] : ak;
                nextItemTd[targetAk] = itemAtlasSliceVal.texture_data[ak];
              });
              itemAtlasSliceVal = Object.assign({}, itemAtlasSliceVal, { texture_data: nextItemTd });
            }
          }
          if (enabledFixes.has("ASSET_CASE_RELINK")) {
            relinkTextureAtlas(itemAtlasSliceVal, actualCaseLookup, globalAssetRenames.filter(function (r) { return r.packIndex === slice.packIndex; }));
          }
          itemTextureJson = deepMergeObjects(itemTextureJson, itemAtlasSliceVal);
        }
      }
      if (terrainTextureSlices.length > 0) {
        terrainTextureJson = { resource_pack_name: "vanilla", texture_name: "atlas.terrain", padding: 8, num_mip_levels: 4, texture_data: {} };
        for (var tts = terrainTextureSlices.length - 1; tts >= 0; tts--) {
          var tSlice = terrainTextureSlices[tts];
          var terrainAtlasSliceVal = tSlice.value;
          if (enabledFixes.has("ID_PREFIX_PROPAGATE")) {
            var terrainAtlasMap = buildAtlasRenameMapForPack(globalAtlasShortnameRenames, tSlice.packIndex, "terrain");
            if (terrainAtlasMap && terrainAtlasSliceVal && terrainAtlasSliceVal.texture_data) {
              var nextTerrainTd = {};
              Object.keys(terrainAtlasSliceVal.texture_data).forEach(function (tk) {
                var targetTk = Object.prototype.hasOwnProperty.call(terrainAtlasMap, tk) ? terrainAtlasMap[tk] : tk;
                nextTerrainTd[targetTk] = terrainAtlasSliceVal.texture_data[tk];
              });
              terrainAtlasSliceVal = Object.assign({}, terrainAtlasSliceVal, { texture_data: nextTerrainTd });
            }
          }
          if (enabledFixes.has("ASSET_CASE_RELINK")) {
            relinkTextureAtlas(terrainAtlasSliceVal, actualCaseLookup, globalAssetRenames.filter(function (r) { return r.packIndex === tSlice.packIndex; }));
          }
          terrainTextureJson = deepMergeObjects(terrainTextureJson, terrainAtlasSliceVal);
        }
      }

      // Propagate renamed IDs across registries, deferred entity/recipe/loot/attachable JSONs, and .lang
      var doIdProp = enabledFixes.has("ID_PREFIX_PROPAGATE") && globalIdRenames.length > 0;
      var doAssetProp = enabledFixes.has("ASSET_CASE_RELINK") && globalAssetRenames.length > 0;

      // Relink and merge sound_definitions.json AFTER globalAssetRenames is populated so Keep Both relinks sound paths
      if (soundDefsSlices.length > 0) {
        var relinkedSoundDefsSlices = soundDefsSlices.map(function (sSlice) {
          var sdVal = sSlice.value;
          if (doAssetProp) {
            var sAssetMap = buildAssetRenameMapForPack(globalAssetRenames, sSlice.packIndex);
            if (sAssetMap) {
              sdVal = replaceStringsDeep(sdVal, sAssetMap).value;
            }
          }
          return { packIndex: sSlice.packIndex, value: sdVal };
        });
        for (var sds = relinkedSoundDefsSlices.length - 1; sds >= 0; sds--) {
          soundDefsJson = deepMergeObjects(soundDefsJson || { format_version: "1.14.0", sound_definitions: {} }, relinkedSoundDefsSlices[sds].value);
        }
        if (enabledFixes.has("SOUND_DEFS_REPAIR") && soundDefsJson) {
          var repairedSd = repairSoundDefinitionsPaths(soundDefsJson);
          soundDefsJson = repairedSd.value;
          report.soundDefsRepaired += repairedSd.repairedCount;
        }
        // Apply explicit Option 1 vs Option 2 sound definition winners (RP::sound_def::<key>)
        if (soundDefsJson && soundDefsJson.sound_definitions) {
          Object.keys(fileResolutions).forEach(function (resKey) {
            if (resKey.indexOf("RP::sound_def::") !== 0) return;
            var sdTargetKey = resKey.slice("RP::sound_def::".length);
            var chosenVal = fileResolutions[resKey];
            if (chosenVal === "SKIP") {
              if (Object.prototype.hasOwnProperty.call(soundDefsJson.sound_definitions, sdTargetKey)) {
                delete soundDefsJson.sound_definitions[sdTargetKey];
                report.skippedConflictsCount++;
              }
            } else if (chosenVal && chosenVal.indexOf("PACK:") === 0) {
              var winPack = parseInt(chosenVal.slice("PACK:".length), 10);
              for (var sdi = 0; sdi < relinkedSoundDefsSlices.length; sdi++) {
                var rSlice = relinkedSoundDefsSlices[sdi];
                if (rSlice.packIndex === winPack && rSlice.value && rSlice.value.sound_definitions &&
                    Object.prototype.hasOwnProperty.call(rSlice.value.sound_definitions, sdTargetKey)) {
                  var winSdObj = deepMergeObjects({}, rSlice.value.sound_definitions[sdTargetKey]);
                  if (enabledFixes.has("SOUND_DEFS_REPAIR")) {
                    var singleWrap = repairSoundDefinitionsPaths({ sound_definitions: { __w: winSdObj } });
                    winSdObj = singleWrap.value.sound_definitions.__w;
                    report.soundDefsRepaired += singleWrap.repairedCount;
                  }
                  soundDefsJson.sound_definitions[sdTargetKey] = winSdObj;
                  report.soundWinnersChosen = (report.soundWinnersChosen || 0) + 1;
                  break;
                }
              }
            }
          });
        }
      }

      // Apply pack-scoped ID renames & atlas shortname renames to blocks.json & crafting_item_catalog.json slices BEFORE merging
      if (blocksSlices.length > 0) {
        for (var bsi = blocksSlices.length - 1; bsi >= 0; bsi--) {
          var bSlice = blocksSlices[bsi];
          var bVal = bSlice.value;
          if (doIdProp) {
            var bRenames = globalIdRenames.filter(function (r) { return r.packIndex === bSlice.packIndex; });
            if (bRenames.length > 0) bVal = propagateIdRenamesInObject(bVal, bRenames);
          }
          if (enabledFixes.has("ID_PREFIX_PROPAGATE")) {
            var bAtlasMap = buildAtlasRenameMapForPack(globalAtlasShortnameRenames, bSlice.packIndex, "terrain");
            if (bAtlasMap) bVal = rewriteAtlasShortnamesInObject(bVal, bAtlasMap, true).value;
          }
          blocksJson = deepMergeObjects(blocksJson || {}, bVal);
        }
      }
      if (soundsSlices.length > 0) {
        function renameSoundSectionKeys(sectionObj, renames) {
          if (!sectionObj || typeof sectionObj !== "object") return sectionObj;
          var nextSec = Object.assign({}, sectionObj);
          for (var ri = 0; ri < renames.length; ri++) {
            var rn = renames[ri];
            if (Object.prototype.hasOwnProperty.call(nextSec, rn.fromId) && !Object.prototype.hasOwnProperty.call(nextSec, rn.toId)) {
              nextSec[rn.toId] = nextSec[rn.fromId];
              delete nextSec[rn.fromId];
            }
          }
          return nextSec;
        }
        for (var ss = soundsSlices.length - 1; ss >= 0; ss--) {
          var sSlice = soundsSlices[ss];
          var sVal = sSlice.value;
          if (doIdProp) {
            var sRenames = globalIdRenames.filter(function (r) { return r.packIndex === sSlice.packIndex; });
            if (sRenames.length > 0 && sVal && typeof sVal === "object") {
              sVal = Object.assign({}, sVal);
              if (sVal.block_sounds) sVal.block_sounds = renameSoundSectionKeys(sVal.block_sounds, sRenames);
              if (sVal.entity_sounds && sVal.entity_sounds.entities) {
                sVal.entity_sounds = Object.assign({}, sVal.entity_sounds, {
                  entities: renameSoundSectionKeys(sVal.entity_sounds.entities, sRenames)
                });
              }
              if (sVal.individual_event_sounds && sVal.individual_event_sounds.events) {
                sVal.individual_event_sounds = Object.assign({}, sVal.individual_event_sounds, {
                  events: renameSoundSectionKeys(sVal.individual_event_sounds.events, sRenames)
                });
              }
              if (sVal.interactive_sounds && sVal.interactive_sounds.block_sounds) {
                sVal.interactive_sounds = Object.assign({}, sVal.interactive_sounds, {
                  block_sounds: renameSoundSectionKeys(sVal.interactive_sounds.block_sounds, sRenames)
                });
              }
            }
          }
          soundsJson = deepMergeObjects(soundsJson || {}, sVal);
        }
      }
      if (craftingCatalogSlices.length > 0) {
        var resolvedCatalogSlices = craftingCatalogSlices.map(function (cSlice) {
          if (!doIdProp) return cSlice.value;
          var cRenames = globalIdRenames.filter(function (r) { return r.packIndex === cSlice.packIndex; });
          return cRenames.length > 0 ? propagateIdRenamesInCatalog(cSlice.value, cRenames) : cSlice.value;
        });
        craftingCatalogJson = mergeCraftingCatalogs(resolvedCatalogSlices);
      }

      for (var dj = 0; dj < deferredJsonFiles.length; dj++) {
        var dItem = deferredJsonFiles[dj];
        var changed = dItem.alwaysRewrite;
        var currentObj = dItem.parsedValue;
        if (doIdProp) {
          var idMapForPack = buildIdRenameMapForPack(globalIdRenames, dItem.packIndex);
          if (idMapForPack) {
            var nextObjId = replaceStringsDeep(currentObj, idMapForPack);
            if (nextObjId.changed) {
              currentObj = nextObjId.value;
              changed = true;
            }
          }
        }
        if (enabledFixes.has("ID_PREFIX_PROPAGATE") && globalAtlasShortnameRenames.length > 0) {
          var djAtlasItemMap = buildAtlasRenameMapForPack(globalAtlasShortnameRenames, dItem.packIndex, "item");
          var djAtlasTerrainMap = buildAtlasRenameMapForPack(globalAtlasShortnameRenames, dItem.packIndex, "terrain");
          var combinedAtlasMap = null;
          if (djAtlasItemMap || djAtlasTerrainMap) {
            combinedAtlasMap = Object.create(null);
            if (djAtlasItemMap) Object.assign(combinedAtlasMap, djAtlasItemMap);
            if (djAtlasTerrainMap) Object.assign(combinedAtlasMap, djAtlasTerrainMap);
            var atlasTargetRes = rewriteAtlasShortnamesInObject(currentObj, combinedAtlasMap, false);
            if (atlasTargetRes.changed) {
              currentObj = atlasTargetRes.value;
              changed = true;
            }
          }
        }
        if (doAssetProp) {
          var assetMapForPack = buildAssetRenameMapForPack(globalAssetRenames, dItem.packIndex);
          if (assetMapForPack) {
            var nextObjAsset = replaceStringsDeep(currentObj, assetMapForPack);
            if (nextObjAsset.changed) {
              currentObj = nextObjAsset.value;
              changed = true;
            }
          }
        }
        if (changed) {
          safeAddToZip(dItem.zipPath, encodeTextUtf8(JSON.stringify(currentObj, null, 2)));
        } else {
          safeAddToZip(dItem.zipPath, dItem.rawBytes);
        }
      }

      // Mark-II: Rewrite exact renamed identifiers inside .mcfunction files so commands keep working
      for (var mfi = 0; mfi < deferredMcfunctionFiles.length; mfi++) {
        var mfItem = deferredMcfunctionFiles[mfi];
        var nextFnText = mfItem.text;
        var fnChanged = false;
        if (doIdProp) {
          var mfRenames = globalIdRenames.filter(function (r) { return r.packIndex === mfItem.packIndex; });
          if (mfRenames.length > 0) {
            for (var mr = 0; mr < mfRenames.length; mr++) {
              var escapedFrom = mfRenames[mr].fromId.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
              var idRe = new RegExp("(^|[^A-Za-z0-9_:])" + escapedFrom + "(?=$|[^A-Za-z0-9_])", "g");
              var replaced = nextFnText.replace(idRe, "$1" + mfRenames[mr].toId);
              if (replaced !== nextFnText) {
                nextFnText = replaced;
                fnChanged = true;
              }
            }
          }
        }
        if (fnChanged) {
          report.mcfunctionsPatched++;
          safeAddToZip(mfItem.zipPath, encodeTextUtf8(nextFnText));
        } else {
          safeAddToZip(mfItem.zipPath, mfItem.rawBytes);
        }
      }

      if (doIdProp) {
        langMaps.forEach(function (lmBucket) {
          var lm = lmBucket.map;
          globalIdRenames.forEach(function (pair) {
            var packLang = langEntriesByPack.get(lmBucket.lowerPath + "::" + pair.packIndex);
            var langTemplates = [
              ["item.", ".name"],
              ["item.", ""],
              ["tile.", ".name"],
              ["tile.", ""],
              ["entity.", ".name"],
              ["entity.", ""],
              ["item.spawn_egg.entity.", ".name"]
            ];
            for (var lti = 0; lti < langTemplates.length; lti++) {
              var pre = langTemplates[lti][0];
              var suf = langTemplates[lti][1];
              var fromK = pre + pair.fromId + suf;
              var toK = pre + pair.toId + suf;
              var copiedVal = (packLang && packLang.get(fromK)) || lm.get(fromK);
              if (copiedVal !== undefined) {
                lm.set(toK, copiedVal);
              }
            }
          });
        });
      }

      // Write merged registries
      if (blocksJson) safeAddToZip(rootFolderName + "/blocks.json", encodeTextUtf8(JSON.stringify(blocksJson, null, 2)));
      if (craftingCatalogJson) safeAddToZip(rootFolderName + "/item_catalog/crafting_item_catalog.json", encodeTextUtf8(JSON.stringify(craftingCatalogJson, null, 2)));
      if (itemTextureJson) safeAddToZip(rootFolderName + "/textures/item_texture.json", encodeTextUtf8(JSON.stringify(itemTextureJson, null, 2)));
      if (terrainTextureJson) safeAddToZip(rootFolderName + "/textures/terrain_texture.json", encodeTextUtf8(JSON.stringify(terrainTextureJson, null, 2)));
      if (flipbookJson) safeAddToZip(rootFolderName + "/textures/flipbook_textures.json", encodeTextUtf8(JSON.stringify(flipbookJson, null, 2)));
      if (soundsJson) safeAddToZip(rootFolderName + "/sounds.json", encodeTextUtf8(JSON.stringify(soundsJson, null, 2)));
      if (soundDefsJson) safeAddToZip(rootFolderName + "/sounds/sound_definitions.json", encodeTextUtf8(JSON.stringify(soundDefsJson, null, 2)));
      if (biomesClientJson) safeAddToZip(rootFolderName + "/biomes_client.json", encodeTextUtf8(JSON.stringify(biomesClientJson, null, 2)));
      if (uiDefsJson && Array.isArray(uiDefsJson.ui_defs)) {
        if (enabledFixes.has("UI_DEFS_AUTO_SYNC")) {
          var repairedDefs = [];
          var seenUiDefs = new Set();
          for (var udi = 0; udi < uiDefsJson.ui_defs.length; udi++) {
            var rawDef = String(uiDefsJson.ui_defs[udi] || "");
            var normDef = normalizePath(rawDef.replace(/\\/g, "/"));
            var fullDefKey = (rootFolderName + "/" + normDef).toLowerCase();
            if (!normDef || !writtenPaths.has(fullDefKey)) {
              report.uiDefsRepaired++;
              continue;
            }
            var actualDefRel = actualCaseLookup.get(normDef.toLowerCase()) || normDef;
            if (actualDefRel !== rawDef) {
              report.uiDefsRepaired++;
            }
            if (!seenUiDefs.has(actualDefRel.toLowerCase())) {
              seenUiDefs.add(actualDefRel.toLowerCase());
              repairedDefs.push(actualDefRel);
            }
          }
          uiDefsJson = { ui_defs: repairedDefs };
        }
        safeAddToZip(rootFolderName + "/ui/_ui_defs.json", encodeTextUtf8(JSON.stringify(uiDefsJson, null, 2)));
      }
      if (globalVarsJson) safeAddToZip(rootFolderName + "/ui/_global_variables.json", encodeTextUtf8(JSON.stringify(globalVarsJson, null, 2)));
      if (languagesSet.size > 0) {
        safeAddToZip(rootFolderName + "/texts/languages.json", encodeTextUtf8(JSON.stringify(Array.from(languagesSet), null, 2)));
      }
      langMaps.forEach(function (lmBucket) {
        safeAddToZip(rootFolderName + "/" + lmBucket.relPath, encodeTextUtf8(serializeLangMap(lmBucket.map)));
      });
      if (tickJsonValues.length > 0) {
        var uniqueTickValues = Array.from(new Set(tickJsonValues));
        report.tickFunctionsMerged += uniqueTickValues.length;
        safeAddToZip(rootFolderName + "/functions/tick.json", encodeTextUtf8(JSON.stringify({ values: uniqueTickValues }, null, 2)));
      }
      if (texturesListEntries.length > 0) {
        var uniqueTexList = [];
        var seenTexList = new Set();
        for (var tx = 0; tx < texturesListEntries.length; tx++) {
          var tEntry = texturesListEntries[tx];
          var resolvedPath = tEntry.path;
          if (doAssetProp) {
            var tlMap = buildAssetRenameMapForPack(globalAssetRenames, tEntry.packIndex);
            if (tlMap && Object.prototype.hasOwnProperty.call(tlMap, resolvedPath)) {
              resolvedPath = tlMap[resolvedPath];
            }
          }
          if (!seenTexList.has(resolvedPath)) {
            seenTexList.add(resolvedPath);
            uniqueTexList.push(resolvedPath);
          }
        }
        safeAddToZip(rootFolderName + "/textures/textures_list.json", encodeTextUtf8(JSON.stringify(uniqueTexList, null, 2)));
      }
      if (packIconBytes) {
        safeAddToZip(rootFolderName + "/pack_icon.png", packIconBytes);
      }

      // Generate unified fault-tolerant Script API barrel if BP has active script entries
      var uniqueBarrel = Array.from(new Set(barrelImports));
      var finalScriptEntry = null;
      if (scopeName === "BP" && uniqueBarrel.length > 0) {
        if (uniqueBarrel.length === 1 && !enabledFixes.has("SCRIPT_ISOLATE_BARREL")) {
          finalScriptEntry = "scripts/" + uniqueBarrel[0].replace(/^\.\//, "");
          report.scriptIsolationMode = "STATIC_SINGLE";
        } else if (uniqueBarrel.length >= 2 && enabledFixes.has("SCRIPT_ISOLATE_BARREL") && compareVersions(targetEngineVersion, [1, 20, 30]) >= 0) {
          var dynLines = [
            "// Auto-generated by MCForge Mark-II Fault-Tolerant Script Loader",
            "// Isolates every mod inside its own error boundary so one crash never breaks other mods.",
            "const __mcforgeEntries = ["
          ];
          for (var di = 0; di < uniqueBarrel.length; di++) {
            dynLines.push("  " + JSON.stringify(uniqueBarrel[di]) + (di < uniqueBarrel.length - 1 ? "," : ""));
          }
          dynLines.push("];");
          dynLines.push("for (const __entry of __mcforgeEntries) {");
          dynLines.push("  import(__entry).catch((err) => {");
          dynLines.push("    console.warn(\"[MCForge] Script isolated after error in \" + __entry + \": \" + err);");
          dynLines.push("  });");
          dynLines.push("}");
          safeAddToZip(rootFolderName + "/scripts/mcforge_entry.js", encodeTextUtf8(dynLines.join("\n") + "\n"));
          finalScriptEntry = "scripts/mcforge_entry.js";
          report.scriptBarrelGenerated = true;
          report.scriptIsolationMode = "FAULT_TOLERANT_DYNAMIC";
        } else {
          var barrelLines = [
            "// Auto-generated by MCForge Offline Addon Merger",
            "// Isolates and loads merged Behavior Pack script entry points safely."
          ];
          for (var bi = 0; bi < uniqueBarrel.length; bi++) {
            barrelLines.push("import " + JSON.stringify(uniqueBarrel[bi]) + ";");
          }
          safeAddToZip(rootFolderName + "/scripts/mcforge_entry.js", encodeTextUtf8(barrelLines.join("\n") + "\n"));
          finalScriptEntry = "scripts/mcforge_entry.js";
          report.scriptBarrelGenerated = true;
          report.scriptIsolationMode = "STATIC_BARREL";
        }
      }

      var headerUuid = enabledFixes.has("MANIFEST_UUID_LINK") ? generateUuidV4() : (subpacks[0].headerUuid || generateUuidV4());
      var moduleType = scopeName === "BP" ? "data" : "resources";
      var modules = [
        {
          description: "MCForge Merged " + (scopeName === "BP" ? "Behavior" : "Resource") + " Module",
          type: moduleType,
          uuid: generateUuidV4(),
          version: [1, 0, 0]
        }
      ];
      if (scopeName === "BP" && finalScriptEntry) {
        modules.push({
          description: "MCForge Unified Script Module",
          type: "script",
          language: "javascript",
          uuid: generateUuidV4(),
          version: [1, 0, 0],
          entry: finalScriptEntry
        });
      }

      var manifestDependencies = [];
      combinedScriptDeps.forEach(function (ver, modName) {
        manifestDependencies.push({
          module_name: modName,
          version: ver
        });
      });

      var manifestObj = {
        format_version: 2,
        header: {
          name: (config.outputPackName || "MCForge Merged Addon") + " (" + scopeName + ")",
          description: "Merged cleanly offline by MCForge (" + subpacks.length + " " + scopeName + " sub-packs combined).",
          uuid: headerUuid,
          version: [1, 0, 0],
          min_engine_version: enabledFixes.has("ENGINE_VERSION_ALIGN") ? targetEngineVersion : subpacks[0].minEngineVersion
        },
        modules: modules
      };
      if (manifestDependencies.length > 0) {
        manifestObj.dependencies = manifestDependencies;
      }
      if (mergedCapabilities.size > 0) {
        manifestObj.capabilities = Array.from(mergedCapabilities);
      }

      return {
        rootFolderName: rootFolderName,
        headerUuid: headerUuid,
        manifestObj: manifestObj
      };
    }

    // Mark-II Atlas Shield: detect & separate conflicting custom mod atlas shortnames BEFORE BP/RP merge
    var globalAtlasShortnameRenames = []; // { packIndex, kind: "item"|"terrain", fromKey, toKey }
    if (enabledFixes.has("ID_PREFIX_PROPAGATE") && rpSubpacks.length > 1) {
      var atlasSpecs = [
        { lp: "textures/item_texture.json", kind: "item" },
        { lp: "textures/terrain_texture.json", kind: "terrain" }
      ];
      for (var asIdx = 0; asIdx < atlasSpecs.length; asIdx++) {
        var spec = atlasSpecs[asIdx];
        var keyOwners = new Map(); // shortName -> [{ packIndex, nsPrefix, valueJson, isCustom }]
        for (var rpi = 0; rpi < rpSubpacks.length; rpi++) {
          var rsp = rpSubpacks[rpi];
          var aFile = findCaseInsensitiveFile(rsp.files, spec.lp);
          if (!aFile) continue;
          var aParsed = tryParseJsonc(decodeFileText(aFile));
          if (!aParsed.ok || !aParsed.value || !aParsed.value.texture_data) continue;
          var keptForRsp = getKeptOptionsSetForPack(rsp.packIndex);
          var filteredAtlas = filterRegistryObjectByOptions(spec.lp, aParsed.value, rsp, keptForRsp, mergePackContext);
          if (!filteredAtlas || !filteredAtlas.texture_data) continue;
          var rspNs = mergePackContext.customNamespacesByPack.get(rsp.packIndex);
          var rspRefs = mergePackContext.customAssetRefsByPack.get(rsp.packIndex);
          Object.keys(filteredAtlas.texture_data).forEach(function (ak) {
            var isCust = isKeyCustomModScoped(ak, filteredAtlas.texture_data[ak], rspNs, rspRefs);
            if (!keyOwners.has(ak)) keyOwners.set(ak, []);
            keyOwners.get(ak).push({
              packIndex: rsp.packIndex,
              nsPrefix: rsp.nsPrefix,
              valueJson: JSON.stringify(filteredAtlas.texture_data[ak]),
              isCustom: isCust
            });
          });
        }
        keyOwners.forEach(function (owners, shortName) {
          var uniqPacks = [];
          var seenPk = new Set();
          for (var oi = 0; oi < owners.length; oi++) {
            if (!seenPk.has(owners[oi].packIndex)) {
              seenPk.add(owners[oi].packIndex);
              uniqPacks.push(owners[oi]);
            }
          }
          if (uniqPacks.length <= 1) return;
          var val0 = uniqPacks[0].valueJson;
          if (uniqPacks.every(function (u) { return u.valueJson === val0; })) return;
          // Only auto-separate when ALL conflicting packs use this as a custom mod shortname (never split vanilla texture overrides!)
          if (!uniqPacks.every(function (u) { return u.isCustom; })) return;
          for (var ui = 1; ui < uniqPacks.length; ui++) {
            var prefixedKey = uniqPacks[ui].nsPrefix + "_" + shortName;
            if (prefixedKey !== shortName) {
              globalAtlasShortnameRenames.push({
                packIndex: uniqPacks[ui].packIndex,
                kind: spec.kind,
                fromKey: shortName,
                toKey: prefixedKey
              });
              report.atlasIconsSeparated++;
            }
          }
        });
      }
    }

    if (onProgress) onProgress(48, "Merging Behavior Pack registries & scripts...");
    var bpResult = mergeScope(bpSubpacks, "BP", "merged_bp");
    // Free BP subpack binary payloads promptly
    bpSubpacks.forEach(function (s) { s.files.clear(); });

    if (onProgress) onProgress(64, "Merging Resource Pack textures & registries...");
    var rpResult = mergeScope(rpSubpacks, "RP", "merged_rp");
    rpSubpacks.forEach(function (s) { s.files.clear(); });

    // Bidirectionally link BP <-> RP dependencies when Make Compatible is enabled
    if (bpResult && rpResult && enabledFixes.has("MANIFEST_UUID_LINK")) {
      if (!bpResult.manifestObj.dependencies) bpResult.manifestObj.dependencies = [];
      bpResult.manifestObj.dependencies.push({
        uuid: rpResult.headerUuid,
        version: [1, 0, 0]
      });
      if (!rpResult.manifestObj.dependencies) rpResult.manifestObj.dependencies = [];
      rpResult.manifestObj.dependencies.push({
        uuid: bpResult.headerUuid,
        version: [1, 0, 0]
      });
    }

    if (bpResult) {
      safeAddToZip(bpResult.rootFolderName + "/manifest.json", encodeTextUtf8(JSON.stringify(bpResult.manifestObj, null, 2)));
    }
    if (rpResult) {
      safeAddToZip(rpResult.rootFolderName + "/manifest.json", encodeTextUtf8(JSON.stringify(rpResult.manifestObj, null, 2)));
    }

    report.deepMergedRegistries = Array.from(new Set(report.deepMergedRegistries));
    report.writtenEntryCount = writtenPaths.size;

    if (onProgress) onProgress(76, "Streaming final .mcaddon archive...");

    var totalBytesOut = 0;
    await new Promise(function (resolve, reject) {
      var streamFailed = false;
      try {
        var zipStream = outZip.generateInternalStream({
          type: "uint8array",
          streamFiles: true,
          compression: "DEFLATE",
          compressionOptions: { level: 6 }
        });
        zipStream
          .on("data", function (chunk, metadata) {
            if (streamFailed) return;
            try {
              totalBytesOut += chunk.length;
              if (onChunkBase64) {
                onChunkBase64(uint8ToBase64(chunk));
              }
              if (onProgress && metadata && typeof metadata.percent === "number") {
                var pct = 76 + Math.round((metadata.percent / 100) * 23);
                onProgress(Math.min(99, pct), "Compressing " + (metadata.currentFile || "addon") + "...");
              }
            } catch (chunkErr) {
              streamFailed = true;
              if (typeof zipStream.pause === "function") zipStream.pause();
              reject(chunkErr);
            }
          })
          .on("error", function (err) {
            if (streamFailed) return;
            streamFailed = true;
            reject(err);
          })
          .on("end", function () {
            if (!streamFailed) resolve();
          })
          .resume();
      } catch (err) {
        if (!streamFailed) {
          streamFailed = true;
          reject(err);
        }
      }
    });

    report.outputSizeBytes = totalBytesOut;
    if (onProgress) onProgress(100, "Merge complete!");
    return report;
  }

  function applyIdPrefix(identifier, prefix) {
    var parts = String(identifier || "").split(":");
    if (parts.length === 2) {
      return parts[0] + ":" + prefix + "_" + parts[1];
    }
    return prefix + "_" + identifier;
  }

  function rewriteIdentifierInParsedJson(jsonObj, extractedMeta, newId) {
    if (!jsonObj || typeof jsonObj !== "object") return;
    if (extractedMeta.kind === "entity" && jsonObj["minecraft:entity"] && jsonObj["minecraft:entity"].description) {
      jsonObj["minecraft:entity"].description.identifier = newId;
    } else if (extractedMeta.kind === "block" && jsonObj["minecraft:block"] && jsonObj["minecraft:block"].description) {
      jsonObj["minecraft:block"].description.identifier = newId;
    } else if (extractedMeta.kind === "item" && jsonObj["minecraft:item"] && jsonObj["minecraft:item"].description) {
      jsonObj["minecraft:item"].description.identifier = newId;
    } else if (extractedMeta.kind === "attachable" && jsonObj["minecraft:attachable"] && jsonObj["minecraft:attachable"].description) {
      jsonObj["minecraft:attachable"].description.identifier = newId;
    } else if (extractedMeta.kind === "spawn_rule" && jsonObj["minecraft:spawn_rules"] && jsonObj["minecraft:spawn_rules"].description) {
      jsonObj["minecraft:spawn_rules"].description.identifier = newId;
    } else if (extractedMeta.kind === "recipe") {
      var recipeKeys = ["minecraft:recipe_shaped", "minecraft:recipe_shapeless", "minecraft:recipe_furnace", "minecraft:recipe_brewing_mix", "minecraft:recipe_smithing_transform"];
      for (var rk = 0; rk < recipeKeys.length; rk++) {
        var rNode = jsonObj[recipeKeys[rk]];
        if (rNode && rNode.description && rNode.description.identifier) {
          rNode.description.identifier = newId;
          break;
        }
      }
    }
  }

  function propagateIdRenamesInObject(obj, renames) {
    var next = Object.assign({}, obj);
    for (var i = 0; i < renames.length; i++) {
      var r = renames[i];
      if (Object.prototype.hasOwnProperty.call(next, r.fromId) && !Object.prototype.hasOwnProperty.call(next, r.toId)) {
        next[r.toId] = next[r.fromId];
      }
    }
    return next;
  }

  function propagateIdRenamesInCatalog(catalogObj, renames) {
    if (!catalogObj || !renames || renames.length === 0) return catalogObj;
    var map = Object.create(null);
    for (var i = 0; i < renames.length; i++) {
      map[renames[i].fromId] = renames[i].toId;
    }
    return replaceStringsDeep(catalogObj, map).value;
  }

  function isCrossPropagatableJsonPath(lowerPath) {
    return (
      lowerPath.indexOf("entities/") === 0 ||
      lowerPath.indexOf("entity/") === 0 ||
      lowerPath.indexOf("blocks/") === 0 ||
      lowerPath.indexOf("items/") === 0 ||
      lowerPath.indexOf("attachables/") === 0 ||
      lowerPath.indexOf("recipes/") === 0 ||
      lowerPath.indexOf("loot_tables/") === 0 ||
      lowerPath.indexOf("spawn_rules/") === 0 ||
      lowerPath.indexOf("render_controllers/") === 0 ||
      lowerPath.indexOf("item_catalog/") === 0 ||
      lowerPath.indexOf("trading/") === 0 ||
      lowerPath.indexOf("dialogue/") === 0 ||
      lowerPath.indexOf("features/") === 0 ||
      lowerPath.indexOf("feature_rules/") === 0 ||
      lowerPath.indexOf("worldgen/") === 0
    );
  }

  function buildAtlasRenameMapForPack(renames, packIndex, kind) {
    var map = null;
    for (var i = 0; i < renames.length; i++) {
      var r = renames[i];
      if (r.packIndex !== packIndex || r.kind !== kind) continue;
      if (!map) map = Object.create(null);
      map[r.fromKey] = r.toKey;
    }
    return map;
  }

  function rewriteAtlasShortnamesInObject(node, renameMap, isBlocksJson) {
    var ATLAS_TARGET_KEYS = {
      texture: true, textures: true, icon: true, "minecraft:icon": true,
      default: true, carried: true,
      up: true, down: true, north: true, south: true, east: true, west: true, side: true
    };
    function walk(cur, parentKey) {
      if (typeof cur === "string") {
        if (parentKey && (ATLAS_TARGET_KEYS[parentKey] || isBlocksJson) && Object.prototype.hasOwnProperty.call(renameMap, cur)) {
          return { value: renameMap[cur], changed: true };
        }
        return { value: cur, changed: false };
      }
      if (Array.isArray(cur)) {
        var ac = false;
        var na = new Array(cur.length);
        for (var i = 0; i < cur.length; i++) {
          var ar = walk(cur[i], parentKey);
          na[i] = ar.value;
          if (ar.changed) ac = true;
        }
        return { value: ac ? na : cur, changed: ac };
      }
      if (cur && typeof cur === "object") {
        var oc = false;
        var no = {};
        var ks = Object.keys(cur);
        for (var k = 0; k < ks.length; k++) {
          var key = ks[k];
          var vr = walk(cur[key], key);
          no[key] = vr.value;
          if (vr.changed) oc = true;
        }
        return { value: oc ? no : cur, changed: oc };
      }
      return { value: cur, changed: false };
    }
    return walk(node, "");
  }

  function buildIdRenameMapForPack(renames, packIndex) {
    var map = null;
    for (var i = 0; i < renames.length; i++) {
      if (renames[i].packIndex !== packIndex) continue;
      if (!map) map = Object.create(null);
      map[renames[i].fromId] = renames[i].toId;
    }
    return map;
  }

  function buildAssetRenameMapForPack(renames, packIndex) {
    var map = null;
    for (var i = 0; i < renames.length; i++) {
      var r = renames[i];
      if (r.packIndex !== packIndex) continue;
      if (!map) map = Object.create(null);
      map[r.fromRel] = r.toRel;
      var fromNoExt = r.fromRel.replace(/\.(png|tga|jpg|jpeg|wav|ogg|fsb)$/i, "");
      var toNoExt = r.toRel.replace(/\.(png|tga|jpg|jpeg|wav|ogg|fsb)$/i, "");
      map[fromNoExt] = toNoExt;
    }
    return map;
  }

  function replaceStringsDeep(node, renameMap) {
    if (typeof node === "string") {
      if (Object.prototype.hasOwnProperty.call(renameMap, node)) {
        return { value: renameMap[node], changed: true };
      }
      return { value: node, changed: false };
    }
    if (Array.isArray(node)) {
      var arrChanged = false;
      var nextArr = new Array(node.length);
      for (var i = 0; i < node.length; i++) {
        var res = replaceStringsDeep(node[i], renameMap);
        nextArr[i] = res.value;
        if (res.changed) arrChanged = true;
      }
      return { value: arrChanged ? nextArr : node, changed: arrChanged };
    }
    if (node && typeof node === "object") {
      var objChanged = false;
      var keys = Object.keys(node);
      var nextObj = {};
      for (var k = 0; k < keys.length; k++) {
        var key = keys[k];
        var nextKey = Object.prototype.hasOwnProperty.call(renameMap, key) ? renameMap[key] : key;
        if (nextKey !== key) objChanged = true;
        var valRes = replaceStringsDeep(node[key], renameMap);
        nextObj[nextKey] = valRes.value;
        if (valRes.changed) objChanged = true;
      }
      return { value: objChanged ? nextObj : node, changed: objChanged };
    }
    return { value: node, changed: false };
  }

  function relinkTextureAtlas(atlasJson, actualCaseLookup, assetRenames) {
    if (!atlasJson || !atlasJson.texture_data || typeof atlasJson.texture_data !== "object") return;
    var renameByLowerFrom = new Map();
    for (var r = 0; r < assetRenames.length; r++) {
      var ren = assetRenames[r];
      var fromNoExt = ren.fromRel.replace(/\.(png|tga|jpg|jpeg)$/i, "").toLowerCase();
      var toNoExt = ren.toRel.replace(/\.(png|tga|jpg|jpeg)$/i, "");
      renameByLowerFrom.set(fromNoExt, toNoExt);
    }

    function fixPath(rawStr) {
      if (typeof rawStr !== "string") return rawStr;
      var cleaned = normalizePath(rawStr).replace(/\.(png|tga|jpg|jpeg)$/i, "");
      var renamed = renameByLowerFrom.get(cleaned.toLowerCase());
      if (renamed) {
        return renamed;
      }
      var candExts = [".png", ".tga", ".jpg"];
      for (var c = 0; c < candExts.length; c++) {
        var actual = actualCaseLookup.get((cleaned + candExts[c]).toLowerCase());
        if (actual) {
          return actual.replace(/\.(png|tga|jpg|jpeg)$/i, "");
        }
      }
      return cleaned;
    }

    Object.keys(atlasJson.texture_data).forEach(function (shortKey) {
      var entry = atlasJson.texture_data[shortKey];
      if (!entry) return;
      if (typeof entry.textures === "string") {
        entry.textures = fixPath(entry.textures);
      } else if (Array.isArray(entry.textures)) {
        entry.textures = entry.textures.map(function (t) {
          if (typeof t === "string") return fixPath(t);
          if (t && typeof t.path === "string") {
            return Object.assign({}, t, { path: fixPath(t.path) });
          }
          return t;
        });
      }
    });
  }

  var api = {
    analyzePacks: analyzePacks,
    executeMerge: executeMerge,
    sanitizeJsonc: sanitizeJsonc,
    tryParseJsonc: tryParseJsonc,
    normalizeVersionTuple: normalizeVersionTuple,
    compareVersions: compareVersions,
    generateUuidV4: generateUuidV4,
    mergePlayerEntityJson: mergePlayerEntityJson
  };

  root.MCForgeMergerEngine = api;
  if (typeof module !== "undefined" && module.exports) {
    module.exports = api;
  }
})(typeof window !== "undefined" ? window : globalThis);
