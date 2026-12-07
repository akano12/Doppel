package com.google.android.gms.awareness.fence;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

// Stand-in of AwarenessFence of play-services-awareness 20.0.0, with its static combinators and their overloads, which
// LuaJ chooses between; a fence describes how it was made
public abstract class AwarenessFence {
    public static AwarenessFence named(String name) {
        return new AwarenessFence() {
            @Override
            public String toString() {
                return name;
            }
        };
    }

    private static AwarenessFence combined(String how, Collection<AwarenessFence> fences) {
        List<String> parts = new ArrayList<>();
        for (AwarenessFence fence : fences)
            parts.add(String.valueOf(fence));
        return named(how + "(" + String.join(", ", parts) + ")");
    }

    public static AwarenessFence and(AwarenessFence... fences) {
        return combined("and", Arrays.asList(fences));
    }

    public static AwarenessFence and(Collection<AwarenessFence> fences) {
        return combined("and", fences);
    }

    public static AwarenessFence or(AwarenessFence... fences) {
        return combined("or", Arrays.asList(fences));
    }

    public static AwarenessFence or(Collection<AwarenessFence> fences) {
        return combined("or", fences);
    }

    public static AwarenessFence not(AwarenessFence fence) {
        return named("not(" + fence + ")");
    }

    protected AwarenessFence() {
    }
}
