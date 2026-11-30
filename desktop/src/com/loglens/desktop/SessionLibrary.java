package com.loglens.desktop;

import javax.swing.*;
import java.awt.Component;
import java.util.*;
import java.util.List;

/** Persistent configuration metadata only; never copies or persists captured log bodies. */
final class SessionLibrary {
    static final String ID="loglens.session.id";
    final LightWorkspace workspace;
    final LinkedHashMap<String,Project> projects=new LinkedHashMap<>();
    final LinkedHashMap<String,Entry> entries=new LinkedHashMap<>();
    long revision;
    static final class Project {
        final String id;String name;boolean expanded=true;
        Project(String id,String name){this.id=id;this.name=name;}
    }
    static final class Entry {
        final String id;String title="",query="",file="",project="",platform="Android",device="",deviceLabel="";
        long created=System.currentTimeMillis(),updated=created;
        Entry(String id){this.id=id;}
        Map<String,Object> data(){return WorkspaceState.map("id",id,"title",title,"query",query,"file",file,"project",project,"platform",platform,"device",device,"deviceLabel",deviceLabel,"created",created,"updated",updated);}
    }
    SessionLibrary(LightWorkspace workspace){this.workspace=workspace;}
    String id(Component c){return c instanceof JComponent?Objects.toString(((JComponent)c).getClientProperty(ID),""):"";}
    void bind(Component c,String id){if(c instanceof JComponent)((JComponent)c).putClientProperty(ID,id);}
    Entry entry(Component c){
        if(c==null||workspace.owner.tabs.indexOfComponent(c)<0)return null;
        String id=id(c);Entry e=entries.get(id);
        if(e==null){e=new Entry(UUID.randomUUID().toString());entries.put(e.id,e);bind(c,e.id);revision++;}
        update(e,c);return e;
    }
    void update(Entry e,Component c){
        Desktop.Session session=workspace.owner.first(c);if(session==null)return;
        String name=workspace.sessionName(c),query=session.queryText.getText(),file=session.filePath;
        Desktop.DeviceInfo selected=(Desktop.DeviceInfo)session.device.getSelectedItem();
        String device=selected==null?session.serial:selected.serial,label=selected==null?"":selected.label;
        String platform=selected==null?(session.platformPreference.isEmpty()?e.platform:session.platformPreference):selected.ios()?"iPhone/iPad":"Android";
        if(!e.title.equals(name)||!e.query.equals(query)||!e.file.equals(file)||!e.device.equals(device)||!e.deviceLabel.equals(label)||!e.platform.equals(platform)){
            e.title=name;e.query=query;e.file=file;e.device=device;e.deviceLabel=label;e.platform=platform;e.updated=System.currentTimeMillis();revision++;
        }
    }
    void sync(){for(Component c:workspace.allSessions())entry(c);}
    Component open(String id){for(Component c:workspace.allSessions())if(id.equals(id(c)))return c;return null;}
    void closing(Component c,boolean remember){Entry e=entry(c);if(e==null)return;if(!remember){entries.remove(e.id);workspace.owner.recentSessions.removeIf(saved->e.id.equals(saved.get("sessionId")));}else e.updated=System.currentTimeMillis();revision++;}
    void transfer(Component from,Component to){String id=id(from);if(!id.isEmpty())bind(to,id);}
    Project create(String name){name=validName(name);Project p=new Project(UUID.randomUUID().toString(),name);projects.put(p.id,p);revision++;return p;}
    static String validName(String name){if(name==null||name.trim().isEmpty())throw new IllegalArgumentException("请输入项目名称");name=name.trim();if(name.codePointCount(0,name.length())>80)throw new IllegalArgumentException("项目名称最多 80 个字符");return name;}
    void rename(String id,String name){Project p=projects.get(id);if(p!=null){p.name=validName(name);revision++;}}
    void removeProject(String id){if(projects.remove(id)!=null){for(Entry e:entries.values())if(e.project.equals(id))e.project="";revision++;}}
    void assign(Entry e,String project){if(e==null||entries.get(e.id)!=e)return;if(!project.isEmpty()&&!projects.containsKey(project))return;e.project=project;e.updated=System.currentTimeMillis();revision++;workspace.signature="";workspace.refresh();workspace.owner.saveWorkspace();}
    String projectName(Entry e){Project p=projects.get(e.project);return p==null?"未分组":p.name;}
    List<Entry> sorted(){List<Entry> result=new ArrayList<>(entries.values());result.sort((a,b)->Long.compare(b.updated,a.updated));return result;}
    void activate(Entry e){
        if(e==null||entries.get(e.id)!=e)return;Component opened=open(e.id);if(opened!=null){workspace.openSession(opened);return;}
        workspace.showLogs();workspace.owner.newTab();Component content=workspace.owner.tabs.getSelectedComponent();
        Entry temporary=entries.remove(id(content));bind(content,e.id);Desktop.Session session=workspace.owner.active;session.platformPreference=e.platform;session.updating=true;session.device.removeAllItems();for(Desktop.DeviceInfo candidate:workspace.owner.available)if(candidate.ios()==e.platform.equals("iPhone/iPad"))session.device.addItem(candidate);session.updating=false;
        workspace.owner.tabs.setTitleAt(workspace.owner.tabs.getSelectedIndex(),e.title);session.queryText.setText(e.query);session.queryText.discardUndo();
        if(!e.file.isEmpty()){session.file=true;session.filePath=e.file;session.loadFile(java.nio.file.Paths.get(e.file),false);}
        else if(!e.device.isEmpty()){
            Desktop.DeviceInfo device=new Desktop.DeviceInfo(e.device,e.deviceLabel.isEmpty()?e.device:e.deviceLabel,false,"offline");
            for(Desktop.DeviceInfo available:workspace.owner.available)if(available.serial.equals(e.device)){device=available;break;}
            session.updating=true;session.device.setSelectedItem(device);if(session.device.getSelectedItem()!=device){session.device.addItem(device);session.device.setSelectedItem(device);}session.serial=e.device;session.wanted=true;session.updating=false;
            if(device.online&&!workspace.owner.qa)session.begin(false);
        }
        e.updated=System.currentTimeMillis();revision++;workspace.owner.installTabHeader(workspace.owner.tabs.getSelectedIndex());workspace.owner.saveWorkspace();workspace.refresh();
    }
    Map<String,Object> data(){sync();List<Object> groups=new ArrayList<>(),records=new ArrayList<>(),opened=new ArrayList<>();for(Project p:projects.values())groups.add(WorkspaceState.map("id",p.id,"name",p.name,"expanded",p.expanded));for(Entry e:entries.values())records.add(e.data());for(Component c:workspace.allSessions())opened.add(id(c));return WorkspaceState.map("version",1,"projects",groups,"records",records,"openIds",opened);}
    void restore(Object raw){
        projects.clear();entries.clear();if(!(raw instanceof Map)){migrateRecent();sync();return;}Map<?,?> data=(Map<?,?>)raw;
        Object groups=data.get("projects");if(groups instanceof List)for(Object item:(List<?>)groups)if(item instanceof Map){Map<?,?> m=(Map<?,?>)item;String id=text(m,"id"),name=text(m,"name");if(!id.isEmpty()&&!name.trim().isEmpty()){Project p=new Project(id,name);p.expanded=!Boolean.FALSE.equals(m.get("expanded"));projects.put(id,p);}}
        Object records=data.get("records");if(records instanceof List)for(Object item:(List<?>)records)if(item instanceof Map){Map<?,?> m=(Map<?,?>)item;String id=text(m,"id");if(id.isEmpty())continue;Entry e=new Entry(id);e.title=text(m,"title");e.query=text(m,"query");e.file=text(m,"file");e.project=text(m,"project");if(!projects.containsKey(e.project))e.project="";e.platform=text(m,"platform");e.device=text(m,"device");e.deviceLabel=text(m,"deviceLabel");e.created=number(m.get("created"),e.created);e.updated=number(m.get("updated"),e.created);entries.put(id,e);}
        Object opened=data.get("openIds");if(opened instanceof List){List<?> ids=(List<?>)opened;Set<String> used=new HashSet<>();for(int i=0;i<workspace.owner.tabs.getTabCount()&&i<ids.size();i++){String id=Objects.toString(ids.get(i),"");if(entries.containsKey(id)&&used.add(id))bind(workspace.owner.tabs.getComponentAt(i),id);}}
        sync();revision++;
    }
    void migrateRecent(){for(Map<String,String> saved:workspace.owner.recentSessions){Entry e=new Entry(UUID.randomUUID().toString());e.title=Objects.toString(saved.get("title"),"");e.query=Objects.toString(saved.get("query"),"");e.file=Objects.toString(saved.get("file"),"");entries.put(e.id,e);saved.put("sessionId",e.id);}revision++;}
    static String text(Map<?,?> m,String key){return Objects.toString(m.get(key),"");}
    static long number(Object value,long fallback){return value instanceof Number?((Number)value).longValue():fallback;}
}
