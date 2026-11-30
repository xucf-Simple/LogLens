package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.net.URI;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ApiEnvironments {
    private static final Pattern VARIABLE = Pattern.compile("\\{\\{\\s*([\\p{L}\\p{N}_.-]+)\\s*\\}\\}");
    private final NetworkWorkspace workspace;
    private final Map<String, LinkedHashMap<String, Map<String,Object>>> projects = new LinkedHashMap<>();
    private final Map<String, String> active = new LinkedHashMap<>();

    ApiEnvironments(NetworkWorkspace workspace) { this.workspace = workspace; }

    String activeName(String project) { return active.getOrDefault(project, ""); }

    Map<String,Object> variables(String project) {
        Map<String, Map<String,Object>> choices = projects.get(project);
        return choices == null ? new LinkedHashMap<>() :
            new LinkedHashMap<>(choices.getOrDefault(activeName(project), Collections.emptyMap()));
    }

    static Map<String,Object> parse(String text) {
        Map<String,Object> variables = new LinkedHashMap<>();
        for (Object value : NetworkWorkspace.parsePairs(text, '=')) {
            java.util.List<?> pair = (java.util.List<?>)value;
            variables.put(pair.get(0).toString(), pair.get(1));
        }
        return variables;
    }

    static String expand(String text, Map<String,Object> variables) {
        Matcher matcher = VARIABLE.matcher(text);
        StringBuffer output = new StringBuffer();
        while (matcher.find()) {
            String key = matcher.group(1);
            if (!variables.containsKey(key)) throw new IllegalArgumentException("未定义环境变量：" + key);
            matcher.appendReplacement(output, Matcher.quoteReplacement(Objects.toString(variables.get(key), "")));
        }
        return matcher.appendTail(output).toString();
    }

    static String target(String template, Map<String,Object> variables) {
        URI uri = URI.create(expand(template.trim(), variables));
        if (uri.getHost() == null || uri.getUserInfo() != null ||
            (!"https".equalsIgnoreCase(uri.getScheme()) && !"http".equalsIgnoreCase(uri.getScheme())))
            throw new IllegalArgumentException("请输入完整的 HTTP / HTTPS 地址");
        return uri.getScheme() + "://" + uri.getHost() + (uri.getPort() < 0 ? "" : ":" + uri.getPort());
    }

    void put(String project, String name, Map<String,Object> values) {
        if (!workspace.collectionProjects.containsKey(project)) throw new IllegalArgumentException("请选择一个请求项目");
        String label = name.trim();
        if (label.isEmpty()) throw new IllegalArgumentException("请输入环境名称");
        projects.computeIfAbsent(project, key -> new LinkedHashMap<>()).put(label, new LinkedHashMap<>(values));
        select(project, label);
    }

    void select(String project, String name) {
        if (name.isEmpty()) active.remove(project);
        else if (projects.getOrDefault(project,new LinkedHashMap<>()).containsKey(name)) active.put(project, name);
        workspace.api.updateEnvironment();
        workspace.save();
        workspace.owner.workspace.toolActivity.add("api",name.isEmpty()?"停用项目环境":"切换项目环境","完成");
    }

    Map<String,Object> state() {
        Map<String,Object> value = new LinkedHashMap<>();
        projects.forEach((project, choices) -> {
            Map<String,Object> safe = new LinkedHashMap<>();
            choices.forEach((name, vars) -> safe.put(name, NetworkState.safeDraft(WorkspaceState.map("variables",vars)).get("variables")));
            value.put(project, WorkspaceState.map("active",activeName(project),"choices",safe));
        });
        return value;
    }

    void restore(Object value) {
        projects.clear(); active.clear();
        if (!(value instanceof Map)) return;
        ((Map<?,?>)value).forEach((project, entry) -> {
            if (!(project instanceof String) || !workspace.collectionProjects.containsKey(project) || !(entry instanceof Map)) return;
            Map<?,?> data = (Map<?,?>)entry;
            if (!(data.get("choices") instanceof Map)) return;
            LinkedHashMap<String,Map<String,Object>> profiles = new LinkedHashMap<>();
            ((Map<?,?>)data.get("choices")).forEach((name, vars) -> {
                if (!(name instanceof String) || !(vars instanceof Map)) return;
                Map<String,Object> safe = new LinkedHashMap<>();
                ((Map<?,?>)vars).forEach((key,var) -> { if (key instanceof String && var instanceof String) safe.put((String)key,var); });
                profiles.put((String)name,safe);
            });
            if (!profiles.isEmpty()) projects.put((String)project,profiles);
            String chosen = Objects.toString(data.get("active"),"");
            if (profiles.containsKey(chosen)) active.put((String)project,chosen);
        });
    }

    void menu(JButton anchor, String project) {
        if (!workspace.collectionProjects.containsKey(project)) {
            workspace.message("把请求保存到项目后即可配置项目环境。");
            return;
        }
        JPopupMenu menu = new JPopupMenu();
        ButtonGroup group = new ButtonGroup();
        String current = activeName(project);
        addChoice(menu,group,"不使用项目环境","",current,project);
        for (String name : projects.getOrDefault(project,new LinkedHashMap<>()).keySet())
            addChoice(menu,group,name,name,current,project);
        menu.addSeparator();
        Desktop.item(menu,"新建环境…",() -> edit(project,""));
        if (!current.isEmpty()) {
            Desktop.item(menu,"编辑「"+current+"」…",() -> edit(project,current));
            Desktop.item(menu,"删除当前环境…",() -> {
                if (JOptionPane.showConfirmDialog(anchor,"删除项目环境「"+current+"」？",
                    "删除环境",JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
                projects.get(project).remove(current);
                select(project,"");
            });
        }
        menu.show(anchor,0,anchor.getHeight());
    }

    private void addChoice(JPopupMenu menu, ButtonGroup group, String label, String name, String current, String project) {
        JRadioButtonMenuItem option = new JRadioButtonMenuItem(label,current.equals(name));
        option.putClientProperty("html.disable",true);
        group.add(option); menu.add(option);
        option.addActionListener(e -> select(project,name));
    }

    private void edit(String project, String existing) {
        JTextField name = new JTextField(existing,24);
        name.setEditable(existing.isEmpty());
        JTextArea variables = new JTextArea(8,36);
        variables.setFont(new Font(Font.MONOSPACED,Font.PLAIN,13));
        if (!existing.isEmpty()) projects.get(project).get(existing).forEach((key,value) -> variables.append(key+"="+value+"\n"));
        JPanel panel = new JPanel(new BorderLayout(0,10));
        panel.add(NetworkWorkspace.field("环境名称",name),BorderLayout.NORTH);
        panel.add(NetworkWorkspace.field("每行一项，例如 base_url=https://test.example.com",new JScrollPane(variables)));
        panel.add(new JLabel("请求自己的同名变量优先。常见密钥字段只保留在本次运行。"),BorderLayout.SOUTH);
        while (JOptionPane.showConfirmDialog(workspace.api,panel,"项目环境 · "+workspace.collectionProjects.get(project),
            JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            try {
                if (existing.isEmpty() && projects.getOrDefault(project,new LinkedHashMap<>()).containsKey(name.getText().trim()))
                    throw new IllegalArgumentException("已存在同名环境，请从列表选择后编辑。");
                put(project,name.getText(),parse(variables.getText()));
                return;
            } catch (IllegalArgumentException e) {
                JOptionPane.showMessageDialog(panel,e.getMessage(),"环境变量无效",JOptionPane.WARNING_MESSAGE);
            }
        }
    }
}

