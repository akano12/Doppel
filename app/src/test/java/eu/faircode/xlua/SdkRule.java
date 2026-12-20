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

import org.junit.rules.ExternalResource;

// Runs a test as another Android version, which the unit tests cannot get from Build.VERSION.SDK_INT (0 there):
//   @Rule public final SdkRule sdk = new SdkRule();   then   sdk.set(33);
public class SdkRule extends ExternalResource {
    private final int saved = Util.SDK;

    public void set(int sdk) {
        Util.SDK = sdk;
    }

    @Override
    protected void after() {
        Util.SDK = saved;
    }
}
