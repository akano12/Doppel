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

    Copyright 2026 akano12
 */

package eu.faircode.xlua;

import android.database.CharArrayBuffer;
import android.database.Cursor;
import android.database.CursorWrapper;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;

// A cursor of the media provider whose owner column (MediaStore.MediaColumns.OWNER_PACKAGE_NAME, Android 10 and later)
// is null for the packages the app does not see, like Android leaves it of uninstalled apps (MediaProvider.orphanEntries)
// and like Android 14 and later answer apps targeting them for packages they cannot query; see media_owner.
// The column asks the cursor first, so it raises its own exceptions, which reach the app without the frames of Doppel.
// shortcut: getWrappedCursor of the wrapper of the resolver gives this class, and its getWindow null, where Android gives
// the window with the real owners; upgrade when apps check it
final class OwnerCursor extends CursorWrapper {
    static final String COLUMN = "owner_package_name";

    private final Cursor cursor;
    // By their index: an app can ask for the column more than once
    private final Set<Integer> columns = new HashSet<>();
    private final Predicate<String> visible;

    private OwnerCursor(Cursor cursor, Predicate<String> visible) {
        super(cursor);
        this.cursor = cursor;
        this.visible = visible;
        String[] names = cursor.getColumnNames();
        for (int i = 0; i < names.length; i++)
            if (COLUMN.equalsIgnoreCase(names[i]))
                columns.add(i);
    }

    // Null for a cursor without the column
    static OwnerCursor of(Cursor cursor, Predicate<String> visible) {
        OwnerCursor result = new OwnerCursor(cursor, visible);
        return (result.columns.isEmpty() ? null : result);
    }

    // The cursor of the provider has the real owners
    @Override
    public Cursor getWrappedCursor() {
        return null;
    }

    // MediaProvider writes the text null for some rows it takes the owner of, which stays like for a missing app
    private boolean hidden(String owner) {
        return (owner != null && !owner.isEmpty() && !"null".equals(owner) && !visible.test(owner));
    }

    private static RuntimeException stock(RuntimeException ex) {
        return (RuntimeException) XParam.withoutHookFrames(ex);
    }

    @Override
    public String getString(int index) {
        try {
            String value = cursor.getString(index);
            return (columns.contains(index) && hidden(value) ? null : value);
        } catch (RuntimeException ex) {
            throw stock(ex);
        }
    }

    @Override
    public boolean isNull(int index) {
        try {
            return cursor.isNull(index) || (columns.contains(index) && hidden(cursor.getString(index)));
        } catch (RuntimeException ex) {
            throw stock(ex);
        }
    }

    @Override
    public int getType(int index) {
        try {
            int type = cursor.getType(index);
            return (columns.contains(index) && type == FIELD_TYPE_STRING && hidden(cursor.getString(index)) ? FIELD_TYPE_NULL : type);
        } catch (RuntimeException ex) {
            throw stock(ex);
        }
    }

    @Override
    public byte[] getBlob(int index) {
        try {
            byte[] value = cursor.getBlob(index);
            return (columns.contains(index) && value != null && hidden(cursor.getString(index)) ? null : value);
        } catch (RuntimeException ex) {
            throw stock(ex);
        }
    }

    // Empty, like for null; the buffer of the app never gets the text, a missing one fails like stock
    @Override
    public void copyStringToBuffer(int index, CharArrayBuffer buffer) {
        try {
            if (columns.contains(index) && hidden(cursor.getString(index))) {
                cursor.copyStringToBuffer(index, buffer == null ? null : new CharArrayBuffer(0));
                if (buffer != null)
                    buffer.sizeCopied = 0;
            } else
                cursor.copyStringToBuffer(index, buffer);
        } catch (RuntimeException ex) {
            throw stock(ex);
        }
    }
}
