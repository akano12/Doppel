/*
    This file is part of Doppel.

    Doppel is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Doppel is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with Doppel.  If not, see <http://www.gnu.org/licenses/>.

    Copyright 2017-2019 Marcel Bokhorst (M66B)
    Copyright 2026 akano12
 */

package eu.faircode.xlua;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;

// The files of /dev/__properties__, the property areas, as bytes: their properties, and replacing a value, see
// XParam.setPropertyValues and XParam.getProperties
final class PropertyArea {
    private PropertyArea() {
    }

    // The layout of a property area (bionic system_properties/prop_area.h and prop_info.h, the same on Android 9 to 17,
    // but for the dirty backup area, which only Android 11 and later have, see replace): a header of 128 bytes
    // with the magic and the version, then the data, to which all offsets point. The data starts
    // with the root of a trie of the parts of the names between the dots: each node has the length of its part, the
    // offset of the property it ends, of its siblings before and after it in a binary tree, and of the tree of its
    // children, then the part. A property has a serial, with the length of its value in the top byte, then the value.
    // A value of 92 bytes or more, which only ro. properties have, like a long ro.build.fingerprint, is elsewhere in the
    // data: the serial has the flag of a long value, and the place of the value has an error message of 56 bytes, then the
    // offset of the value from the property. The first int of the header is how much of the data is used.
    // From later releases of Android 14 the folder appcompat_override of /dev/__properties__ has areas of this layout too,
    // which the hooks of opening files fake like the others.
    private static final int MAGIC = 0x504f5250;
    private static final int VERSION = 0xfc6ed0ab;
    private static final int DATA = 128;
    private static final int NODE_PART = 20;
    private static final int VALUE_MAX = 92;
    private static final int LONG_VALUE = 1 << 16;
    private static final int LONG_ERROR = 56;
    private static final byte[] LONG_MESSAGE =
            "Must use __system_property_read_callback() to read".getBytes(StandardCharsets.UTF_8);

    // The properties of the bytes of a property area, by the nodes of the trie (see replace): a node which ends a
    // property has its offset, and a property has its whole name after its value; at most as many nodes as fit
    static String[] list(byte[] area) {
        ByteBuffer buffer = ByteBuffer.wrap(area).order(ByteOrder.nativeOrder());
        List<String> properties = new ArrayList<>();
        try {
            if (buffer.getInt(8) != MAGIC || buffer.getInt(12) != VERSION)
                return new String[0];
            Deque<Integer> nodes = new ArrayDeque<>();
            nodes.push(0);
            for (int steps = 0; !nodes.isEmpty() && steps <= area.length / NODE_PART; steps++) {
                int at = DATA + nodes.pop();
                int offset = buffer.getInt(at + 4);
                if (offset != 0) {
                    int info = DATA + offset;
                    int serial = buffer.getInt(info);
                    int name = info + 4 + VALUE_MAX;
                    int end = name;
                    while (area[end] != 0)
                        end++;
                    properties.add(new String(area, name, end - name, StandardCharsets.UTF_8));
                    if ((serial & LONG_VALUE) == 0)
                        properties.add(new String(area, info + 4, Math.min(serial >>> 24, VALUE_MAX - 1), StandardCharsets.UTF_8));
                    else {
                        int value = info + buffer.getInt(info + 4 + LONG_ERROR);
                        int stop = value;
                        while (area[stop] != 0)
                            stop++;
                        properties.add(new String(area, value, stop - value, StandardCharsets.UTF_8));
                    }
                }
                // The siblings before and after the node and its children
                for (int link = 8; link <= 16; link += 4)
                    if (buffer.getInt(at + link) != 0)
                        nodes.push(buffer.getInt(at + link));
            }
        } catch (IndexOutOfBoundsException ignored) {
            return new String[0];
        }
        return properties.toArray(new String[0]);
    }

    // Replaces the value of a property in the bytes of a property area like Android sets it, also its length in the
    // serial, without the bytes of an older, longer value after it, which Android leaves there, also after a value which is
    // empty now and stays so. From Android 11 a copy of the value before the last change of a property of the area follows
    // the root (the dirty backup area), which is the fake value too when there is one, so no older value is left. A long
    // value with a fake which is not becomes a value in place, like Android keeps a value of that length, a long fake is
    // written over a long value, and one which does not fit there, like of a build whose type has a longer name, goes to the
    // end of the data. The old value, null as for XParam.setPropertyValues, or when the area has no room left.
    static String replace(byte[] area, String name, String value, boolean backup) {
        ByteBuffer buffer = ByteBuffer.wrap(area).order(ByteOrder.nativeOrder());
        try {
            if (buffer.getInt(8) != MAGIC || buffer.getInt(12) != VERSION)
                return null;
            int node = 0;
            for (String part : name.split("\\.", -1)) {
                byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
                node = buffer.getInt(DATA + node + 16);
                // Like bionic compares parts: shorter first, else by their bytes; at most as many steps as nodes fit
                for (int steps = 0; node != 0; steps++) {
                    int at = DATA + node;
                    int length = buffer.getInt(at);
                    int order = (bytes.length != length ? Integer.compare(bytes.length, length) :
                            compareBytes(bytes, area, at + NODE_PART));
                    if (order == 0)
                        break;
                    if (steps > area.length / NODE_PART)
                        return null;
                    node = buffer.getInt(at + (order < 0 ? 8 : 12));
                }
                if (node == 0)
                    return null;
            }
            int offset = buffer.getInt(DATA + node + 4);
            if (offset == 0)
                return null;
            int info = DATA + offset;
            int serial = buffer.getInt(info);
            boolean isLong = ((serial & LONG_VALUE) != 0);
            int at = info + 4 + (isLong ? buffer.getInt(info + 4 + LONG_ERROR) - 4 : 0);
            int end = at;
            if (!isLong)
                end += serial >>> 24;
            else
                while (area[end] != 0)
                    end++;
            if (!isLong && end - at >= VALUE_MAX)
                return null;
            String old = new String(area, at, end - at, StandardCharsets.UTF_8);
            byte[] fake = (old.isEmpty() ? new byte[0] : value.getBytes(StandardCharsets.UTF_8));

            int flags = serial & 0xffffff;
            if (fake.length < VALUE_MAX) {
                if (isLong)
                    Arrays.fill(area, at, end, (byte) 0);
                Arrays.fill(area, info + 4, info + 4 + VALUE_MAX, (byte) 0);
                System.arraycopy(fake, 0, area, info + 4, fake.length);
                buffer.putInt(info, (fake.length << 24) | (flags & ~LONG_VALUE));
            } else if (isLong && fake.length <= end - at) {
                Arrays.fill(area, at, end, (byte) 0);
                System.arraycopy(fake, 0, area, at, fake.length);
            } else {
                int used = buffer.getInt(0);
                int size = (fake.length + 1 + 3) & ~3;
                if (used <= 0 || used > area.length - DATA - size)
                    return null;
                Arrays.fill(area, at, end, (byte) 0);
                Arrays.fill(area, info + 4, info + 4 + VALUE_MAX, (byte) 0);
                System.arraycopy(LONG_MESSAGE, 0, area, info + 4, LONG_MESSAGE.length);
                buffer.putInt(info, (LONG_MESSAGE.length << 24) | flags | LONG_VALUE);
                System.arraycopy(fake, 0, area, DATA + used, fake.length);
                buffer.putInt(info + 4 + LONG_ERROR, DATA + used - info);
                buffer.putInt(0, used + size);
            }
            if (backup) {
                int copy = DATA + NODE_PART;
                boolean dirty = (area[copy] != 0);
                Arrays.fill(area, copy, copy + VALUE_MAX, (byte) 0);
                if (dirty && fake.length < VALUE_MAX)
                    System.arraycopy(fake, 0, area, copy, fake.length);
            }
            return (old.isEmpty() || old.equals(value) ? null : old);
        } catch (IndexOutOfBoundsException ignored) {
            return null;
        }
    }

    // Like strncmp, which compares bytes without a sign
    private static int compareBytes(byte[] part, byte[] area, int at) {
        for (int i = 0; i < part.length; i++)
            if (part[i] != area[at + i])
                return Integer.compare(part[i] & 0xff, area[at + i] & 0xff);
        return 0;
    }
}
