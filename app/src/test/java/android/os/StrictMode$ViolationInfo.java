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

package android.os;

import android.os.strictmode.Violation;

// Stand-in for the hidden report of StrictMode, of which XCore.hideReports hooks the constructor and addLocalStack
@SuppressWarnings("unused")
final class StrictMode$ViolationInfo {
    StrictMode$ViolationInfo(Violation tr, int penaltyMask) {
    }

    void addLocalStack(Throwable t) {
    }
}
