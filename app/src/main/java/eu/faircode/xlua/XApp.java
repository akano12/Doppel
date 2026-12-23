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

import android.content.pm.ApplicationInfo;
import android.os.Parcel;
import android.os.Parcelable;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.List;

class XApp implements Parcelable {
    String packageName;
    int uid;
    int icon;
    String label;
    boolean persistent;
    boolean system;
    boolean forceStop = true;
    long installed = -1; // First install time
    List<XAssignment> assignments;

    XApp() {
    }

    // System server, restricting all of which can make the device boot loop
    boolean isSystemServer() {
        return "android".equals(this.packageName);
    }

    // Stopped when its restrictions or values change; persistent apps are not stopped with a package. forceStop is the
    // setting of the user, else the default for the app, see XProvider.getApps
    boolean stopsAutomatically() {
        return (!this.persistent && this.forceStop);
    }

    // The one rule of automatic stops, for the apps the service lists and for the new apps it stops: never a persistent
    // app and, unless the user set so (the setting forcestop of the app, null when not set), no system app
    static boolean stopsAutomatically(boolean persistent, boolean system, String forceStop) {
        return !persistent && (forceStop == null ? !system : Boolean.parseBoolean(forceStop));
    }

    // From the flags of an application: persistent also is system server, which the system keeps running
    static boolean stopsAutomatically(int flags, String packageName, String forceStop) {
        return stopsAutomatically(isPersistent(flags, packageName), isSystem(flags), forceStop);
    }

    static boolean isPersistent(int flags, String packageName) {
        return ((flags & ApplicationInfo.FLAG_PERSISTENT) != 0 || "android".equals(packageName));
    }

    static boolean isSystem(int flags) {
        return ((flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0);
    }

    // The name shown, the package name when the app has no label
    String getLabel() {
        return (TextUtils.isEmpty(this.label) ? this.packageName : this.label);
    }

    List<XAssignment> getAssignments(String group) {
        List<XAssignment> filtered = new ArrayList<>();
        for (XAssignment assignment : assignments)
            if (group.equals(assignment.group))
                filtered.add(assignment);

        return filtered;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeString(this.packageName);
        dest.writeInt(this.uid);
        dest.writeInt(this.icon);
        dest.writeString(this.label);
        dest.writeByte(this.persistent ? (byte) 1 : (byte) 0);
        dest.writeByte(this.system ? (byte) 1 : (byte) 0);
        dest.writeByte(this.forceStop ? (byte) 1 : (byte) 0);
        dest.writeLong(this.installed);
        dest.writeTypedList(this.assignments);
    }

    byte[] marshall() {
        Parcel parcel = Parcel.obtain();
        try {
            writeToParcel(parcel, 0);
            return parcel.marshall();
        } finally {
            parcel.recycle();
        }
    }

    protected XApp(Parcel in) {
        this.packageName = in.readString();
        this.uid = in.readInt();
        this.icon = in.readInt();
        this.label = in.readString();
        this.persistent = (in.readByte() != 0);
        this.system = (in.readByte() != 0);
        this.forceStop = (in.readByte() != 0);
        this.installed = in.readLong();
        this.assignments = in.createTypedArrayList(XAssignment.CREATOR);
    }

    public static final Parcelable.Creator<XApp> CREATOR = new Parcelable.Creator<XApp>() {
        @Override
        public XApp createFromParcel(Parcel source) {
            return new XApp(source);
        }

        @Override
        public XApp[] newArray(int size) {
            return new XApp[size];
        }
    };
}
