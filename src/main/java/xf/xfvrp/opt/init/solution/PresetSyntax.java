package xf.xfvrp.opt.init.solution;

import xf.xfvrp.base.exception.XFVRPException;
import xf.xfvrp.base.exception.XFVRPExceptionType;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/*
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 *
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 */

/** Reads optional route heads without interpreting the mode-specific stops inside a block. */
public final class PresetSyntax {

    private static final Pattern HEAD_START = Pattern.compile("(?:^\\s*\\{|\\)\\s*,)\\s*\\[");
    private static final Pattern VRP = Pattern.compile("\\{(\\([^()]+\\),)*(\\([^()]+\\))+}");
    private static final Pattern PDP = Pattern.compile("\\{\\s*\\([^(){}]+\\)(\\s*,\\s*\\([^(){}]+\\))*\\s*}");
    private static final Pattern BARE_BLOCK = Pattern.compile("\\(([^()]*)\\)");
    private static final String VALUE = "('(?:''|[^'])*'|[^\\[\\]|',{}()]*)";
    private static final Pattern BLOCK = Pattern.compile("\\s*(?:\\[\\s*" + VALUE + "\\s*\\|\\s*" + VALUE
            + "\\s*\\]\\s*)?\\(([^()]+)\\)\\s*");

    private PresetSyntax() {}

    /** Parses the selected preset grammar, preserving the legacy VRP and PDP formats. */
    public static List<Block> read(String text, boolean pdp) {
        if (HEAD_START.matcher(text).find()) {
            return parse(text);
        }
        if (pdp) {
            if (!PDP.matcher(text.strip()).matches()) {
                throw new XFVRPException(XFVRPExceptionType.ILLEGAL_INPUT, "Invalid PDP preset syntax: " + text);
            }
            return BARE_BLOCK.matcher(text).results().map(match -> new Block(null, null, match.group(1))).toList();
        }
        if (!VRP.matcher(text).matches()) {
            throw new XFVRPException(XFVRPExceptionType.ILLEGAL_INPUT, "The predefined solution string " + text + " is not valid.");
        }
        var blocks = text.substring(1, text.length() - 1).split("\\),\\(");
        blocks[0] = blocks[0].substring(1);
        var last = blocks.length - 1;
        blocks[last] = blocks[last].substring(0, blocks[last].length() - 1);
        var result = new ArrayList<Block>(blocks.length);
        for (var block : blocks) {
            result.add(new Block(null, null, block));
        }
        return List.copyOf(result);
    }

    /** Parses the extended form. Only header values can be quoted; stop syntax is unchanged. */
    private static List<Block> parse(String text) {
        var preset = text.strip();
        if (!preset.startsWith("{") || !preset.endsWith("}")) {
            throw invalid(text);
        }
        var blocks = new ArrayList<Block>();
        var matcher = BLOCK.matcher(preset);
        int end = preset.length() - 1;
        int pos = 1;
        while (pos < end && matcher.region(pos, end).lookingAt()) {
            blocks.add(new Block(value(matcher.group(1)), value(matcher.group(2)), matcher.group(3)));
            pos = matcher.end();
            if (pos == end) {
                return List.copyOf(blocks);
            }
            if (preset.charAt(pos++) != ',') {
                break;
            }
        }
        throw invalid(text);
    }

    private static String value(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        var value = text.strip();
        if (value.startsWith("'")) {
            return value.substring(1, value.length() - 1).replace("''", "'");
        }
        return value;
    }

    private static XFVRPException invalid(String text) {
        return new XFVRPException(XFVRPExceptionType.ILLEGAL_INPUT, "Invalid route preset syntax: " + text);
    }

    /** One route block with optional imported depot and vehicle IDs. */
    public record Block(String depot, String vehicle, String stops) {
        /** Reports whether at least one assignment was supplied. */
        public boolean hasAssignments() {
            return depot != null || vehicle != null;
        }
    }
}
