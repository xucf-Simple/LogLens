package com.loglens.desktop;
import java.util.*;

/** Presentation slots only; hidden entries remain in the owning session/favorite model. */
final class SidebarSlots<T> {
    int capacity;
    SidebarSlots(){this(3);}
    SidebarSlots(int capacity){if(capacity<0)throw new IllegalArgumentException("capacity");this.capacity=capacity;}
    final List<T> visible=new ArrayList<>();
    int effectiveCapacity(){return capacity<=0?Integer.MAX_VALUE:capacity;}
    void setCapacity(int next){if(next<0)throw new IllegalArgumentException("capacity");capacity=next;int cap=effectiveCapacity();while(visible.size()>cap)visible.remove(visible.size()-1);}
    void sync(List<T> all,T selected){int cap=effectiveCapacity();visible.removeIf(v->!all.contains(v));while(visible.size()>cap)visible.remove(visible.size()-1);for(T value:all)if(visible.size()<cap&&!visible.contains(value))visible.add(value);if(selected!=null&&all.contains(selected)&&!visible.contains(selected))promote(selected,null);}
    void promote(T value,T replacement){int cap=effectiveCapacity();if(value==null||visible.contains(value))return;int at=visible.indexOf(replacement);if(at>=0&&at<cap)visible.set(at,value);else if(visible.size()<cap)visible.add(value);else visible.set(cap-1,value);}
    List<T> remaining(List<T> all){List<T> values=new ArrayList<>(all);values.removeAll(visible);return values;}
    void restore(List<T> values){int cap=effectiveCapacity();visible.clear();for(T value:values)if(value!=null&&!visible.contains(value)&&visible.size()<cap)visible.add(value);}
}
