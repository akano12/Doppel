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

import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;

// A cursor of the media provider whose owner column (MediaStore.MediaColumns.OWNER_PACKAGE_NAME, Android 10 and later)
// is null for the packages the app does not see, like Android leaves it of uninstalled apps (MediaProvider.orphanEntries)
// and like Android 14 and later answer apps targeting them for packages they cannot query; see media_owner.
// The column asks the cursor first, so it raises its own exceptions, which reach the app without the frames of Doppel.
// shortcut: getWrappedCursor of the wrapper of the resolver gives this class, upgrade when apps check it
final class OwnerCursor extends CursorWrapper {
    static final String COLUMN = "owner_package_name";

    private final Cursor cursor;
    private final int column;
    private final Predicate<String> visible;
    // Per cursor: XParam does not keep the lookups of packages it finds no app of, which a gallery would repeat per row
    private final Map<String, Boolean> hidden = new HashMap<>();

    OwnerCursor(Cursor cursor, int column, Predicate<String> visible) {
        super(cursor);
        this.cursor = cursor;
        this.column = column;
        this.visible = visible;
    }

    // MediaProvider writes the text null for some rows it takes the owner of, which stays like for a missing app
    private boolean hidden(String owner) {
        if (owner == null || owner.isEmpty() || "null".equals(owner))
            return false;
        Boolean result = hidden.get(owner);
        if (result == null) {
            result = !visible.test(owner);
            hidden.put(owner, result);
        }
        return result;
    }

    private static RuntimeException stock(RuntimeException ex) {
        return (RuntimeException) XParam.withoutHookFrames(ex);
    }

    @Override
    public String getString(int index) {
        try {
            String value = cursor.getString(index);
            return (index == column && hidden(value) ? null : value);
        } catch (RuntimeException ex) {
            throw stock(ex);
        }
    }

    @Override
    public boolean isNull(int index) {
        try {
            return cursor.isNull(index) || (index == column && hidden(cursor.getString(index)));
        } catch (RuntimeException ex) {
            throw stock(ex);
        }
    }

    @Override
    public int getType(int index) {
        try {
            int type = cursor.getType(index);
            return (index == column && type == FIELD_TYPE_STRING && hidden(cursor.getString(index)) ? FIELD_TYPE_NULL : type);
        } catch (RuntimeException ex) {
            throw stock(ex);
        }
    }

    @Override
    public byte[] getBlob(int index) {
        try {
            byte[] value = cursor.getBlob(index);
            return (index == column && value != null && hidden(cursor.getString(index)) ? null : value);
        } catch (RuntimeException ex) {
            throw stock(ex);
        }
    }

    // Empty, like for null; the buffer of the app never gets the text, a missing one fails like stock
    @Override
    public void copyStringToBuffer(int index, CharArrayBuffer buffer) {
        try {
            if (index == column && hidden(cursor.getString(index))) {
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
