package com.cncamera.shell;

import java.net.URL;
import java.net.URLClassLoader;

public final class ChildFirstHotLoader extends URLClassLoader {
    public ChildFirstHotLoader(URL[] urls, ClassLoader parent) {
        super(urls, parent);
    }

    @Override
    protected synchronized Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        Class<?> loaded = findLoadedClass(name);
        if (loaded == null) {
            if (name != null && name.startsWith("com.cncamera.hot.")) {
                try {
                    loaded = findClass(name);
                } catch (ClassNotFoundException ignored) {}
            }
            if (loaded == null) {
                loaded = super.loadClass(name, false);
            }
        }
        if (resolve) resolveClass(loaded);
        return loaded;
    }
}
