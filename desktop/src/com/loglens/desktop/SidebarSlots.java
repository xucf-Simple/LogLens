package com.loglens.desktop;
import java.util.*;

/** Presentation slots only; hidden entries remain in the owning session/favorite model. */
final class SidebarSlots<T> {
    final int capacity;
    SidebarSlots(){this(3);}
    SidebarSlots(int capacity){if(capacity<1)throw new IllegalArgumentException("capacity");this.capacity=capacity;}
    final List<T> visible=new ArrayList<>();
    void sync(List<T> all,T selected){visible.removeIf(v->!all.contains(v));for(T value:all)if(visible.size()<capacity&&!visible.contains(value))visible.add(value);if(selected!=null&&all.contains(selected)&&!visible.contains(selected))promote(selected,null);}
    void promote(T value,T replacement){if(value==null||visible.contains(value))return;int at=visible.indexOf(replacement);if(at>=0)visible.set(at,value);else if(visible.size()<capacity)visible.add(value);else visible.set(capacity-1,value);}
    List<T> remaining(List<T> all){List<T> values=new ArrayList<>(all);values.removeAll(visible);return values;}
    void restore(List<T> values){visible.clear();for(T value:values)if(value!=null&&!visible.contains(value)&&visible.size()<capacity)visible.add(value);}
}
