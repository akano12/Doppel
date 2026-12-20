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

package org.luaj.vm2.lib.jse;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Thread safe cache which keeps neither its keys nor its values alive. A value refers to its key
 * (JavaClass holds its Class), so only weak values let the key, and with it a class loader, be collected.
 * A value which was collected is made again by the caller.
 */
class WeakCache {
	private final Map map = Collections.synchronizedMap(new WeakHashMap());

	Object get(Object key) {
		WeakReference ref = (WeakReference) map.get(key);
		return ref == null? null: ref.get();
	}

	void put(Object key, Object value) {
		map.put(key, new WeakReference(value));
	}
}
