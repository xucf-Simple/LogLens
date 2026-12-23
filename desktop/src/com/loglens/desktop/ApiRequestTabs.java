package com.loglens.desktop;

import javax.swing.*;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.*;
import java.util.List;

/** One editor shared by request tabs. Inactive drafts and responses stay in memory. */
final class ApiRequestTabs extends JPanel {
    private static final int MAX_OPEN = 24;
    final JTabbedPane tabs = new JTabbedPane(JTabbedPane.TOP, JTabbedPane.SCROLL_TAB_LAYOUT);
    private final List<Tab> open = new ArrayList<>();
    private final NetworkWorkspace workspace;
    Tab active;
    boolean switching;

    static final class Tab {
        final JPanel page = new JPanel();
        final JLabel methodBadge = new JLabel();
        final JLabel label = new JLabel();
        Map<String, Object> request;
        String project = "";
        Draft draft;
        boolean dirty, sending, cancelRequested;
        NetworkBridge.Call call;
        Response response = Response.EMPTY;
        Map<String, Object> previous, latest;
    }

    static final class Response {
        static final Response EMPTY = new Response("", "", "尚未发送请求", "");
        final String body, headers, info, file;

        Response(String body, String headers, String info, String file) {
            this.body = body; this.headers = headers; this.info = info; this.file = file;
        }
    }

    private static final class Draft {
        final List<String> text = new ArrayList<>();
        final List<Object> baseline;
        final char[] credential, keyPassword;
        final int method, kind, auth, requestPage, responsePage;
        final Object timeout;
        final boolean proxy, redirect;

        Draft(NetworkWorkspace n) {
            for (JTextComponent field : fields(n)) text.add(field.getText());
            credential = n.credential.getPassword();
            keyPassword = n.clientKeyPassword.getPassword();
            method = n.method.getSelectedIndex(); kind = n.bodyKind.getSelectedIndex(); auth = n.auth.getSelectedIndex();
            timeout = n.timeout.getValue(); proxy = n.viaProxy.isSelected(); redirect = n.redirect.isSelected();
            requestPage = n.api.requestTabs.getSelectedIndex(); responsePage = n.api.responseTabs.getSelectedIndex();
            baseline = new ArrayList<>(n.api.baseline);
        }

        void restore(NetworkWorkspace n) {
            JTextComponent[] fields = fields(n);
            for (int i = 0; i < fields.length; i++) fields[i].setText(text.get(i));
            n.credential.setText(new String(credential)); n.clientKeyPassword.setText(new String(keyPassword));
            n.method.setSelectedIndex(method); n.bodyKind.setSelectedIndex(kind); n.auth.setSelectedIndex(auth);
            n.timeout.setValue(timeout); n.viaProxy.setSelected(proxy); n.redirect.setSelected(redirect);
            n.api.requestTabs.setSelectedIndex(requestPage); n.api.responseTabs.setSelectedIndex(responsePage);
            n.api.baseline = new ArrayList<>(baseline);
        }

        void clearPasswords() {
            Arrays.fill(credential, '\0'); Arrays.fill(keyPassword, '\0');
        }

        private static JTextComponent[] fields(NetworkWorkspace n) {
            return new JTextComponent[]{n.requestName,n.url,n.params,n.headers,n.body,n.variables,n.requestFile,
                n.authUser,n.apiKeyName,n.customCA,n.clientCert,n.clientKey};
        }
    }

    ApiRequestTabs(NetworkWorkspace workspace) {
        super(new BorderLayout(6, 0));
        this.workspace = workspace;
        setOpaque(false);
        setName("api-open-request-tabs");
        tabs.setOpaque(false);
        tabs.setName("api-request-tab-strip");
        tabs.setPreferredSize(new Dimension(320, 34));
        tabs.setMinimumSize(new Dimension(0, 34));
        tabs.putClientProperty("JTabbedPane.tabType", "underlined");
        tabs.putClientProperty("JTabbedPane.tabHeight", 31);
        tabs.putClientProperty("FlatLaf.style","tabSelectionHeight: 2; underlineColor: #3984ce; inactiveUnderlineColor: #3984ce");
        JButton add = SearchSurface.button("add", "新建请求标签页", workspace::newRequestTab);
        add.setFocusable(true);
        add(tabs);
        add(add, BorderLayout.EAST);
        active = append();
        tabs.addChangeListener(e -> {
            int index = tabs.getSelectedIndex();
            if (!switching && index >= 0) select(open.get(index));
        });
    }

    private Tab append() {
        Tab tab = new Tab();
        tab.page.setOpaque(false);
        JPanel header = new JPanel(new BorderLayout(5, 0)) {
            @Override protected void paintComponent(Graphics raw) {
                if (tab != active) return;
                Graphics2D g = (Graphics2D)raw.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(LightWorkspace.NAV_SELECTION);
                g.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
                g.dispose();
            }
        };
        header.setOpaque(false);
        header.setBorder(BorderFactory.createEmptyBorder(3,8,3,4));
        tab.methodBadge.putClientProperty("html.disable", true);
        tab.methodBadge.setFont(tab.label.getFont().deriveFont(Font.BOLD, 9.5f));
        tab.label.putClientProperty("html.disable", true);
        tab.label.setFont(tab.label.getFont().deriveFont(12f));
        header.add(tab.methodBadge, BorderLayout.WEST);
        header.add(tab.label, BorderLayout.CENTER);
        MouseAdapter selectTab = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e)) tabs.setSelectedComponent(tab.page);
            }
        };
        tab.methodBadge.addMouseListener(selectTab);
        tab.label.addMouseListener(selectTab);
        header.addMouseListener(selectTab);
        JButton close = SearchSurface.button("close", "关闭请求标签页", () -> close(tab));
        close.setPreferredSize(new Dimension(18, 18));
        header.add(close, BorderLayout.EAST);
        open.add(tab);
        tabs.addTab("", tab.page);
        tabs.setTabComponentAt(open.size() - 1, header);
        updateLabel(tab, "新请求");
        return tab;
    }

    private void updateLabel(Tab tab, String name) {
        String title = name.trim().isEmpty() ? "新请求" : name;
        String abbreviated = title.codePointCount(0, title.length()) > 18 ? title.substring(0,title.offsetByCodePoints(0,17))+"…" : title;
        String marker = tab.sending ? "↻ " : tab.dirty ? "● " : "";
        String m = "GET";
        if (tab == active && workspace.method.getSelectedItem() != null) {
            m = workspace.method.getSelectedItem().toString();
        } else if (tab.draft != null && tab.draft.method >= 0 && tab.draft.method < workspace.method.getItemCount()) {
            m = workspace.method.getItemAt(tab.draft.method);
        } else if (tab.request != null) {
            Object req = tab.request.get("request");
            m = Objects.toString(req instanceof Map ? ((Map<?, ?>) req).get("method") : tab.request.get("method"), "GET");
        }
        String upM = m.toUpperCase(Locale.ROOT);
        tab.methodBadge.setText(upM.length() > 4 ? upM.substring(0, 3) : upM);
        tab.methodBadge.setForeground(ApiJsonEditor.methodColor(upM));
        tab.label.setText(marker + abbreviated);
        tab.label.setForeground(tab == active ? Desktop.TEXT : Desktop.MUTED);
        tab.label.setFont(tab.label.getFont().deriveFont(tab == active ? Font.BOLD : Font.PLAIN));
        String tip = (title.startsWith("<html>") ? "请求 " : "") + title + (tab.sending ? " · 请求中" : tab.dirty ? " · 有未保存修改" : "");
        tab.label.setToolTipText(tip);
        int index = open.indexOf(tab);
        if (index >= 0) tabs.setToolTipTextAt(index, tip);
    }

    void editorChanged(boolean dirty) {
        if (switching) return;
        active.request = workspace.loadedCollection;
        active.project = workspace.draftProject;
        active.dirty = dirty;
        updateLabel(active, workspace.requestName.getText());
    }

    private void capture() {
        editorChanged(workspace.api.isDirty());
        if (active.draft != null) active.draft.clearPasswords();
        active.draft = new Draft(workspace);
        active.response = new Response(workspace.apiResponse.getText(), workspace.apiHeaders.getText(),
            workspace.responseInfo.getText(), workspace.responseFile);
    }

    boolean openDraft(Map<String, Object> data, String project, Map<String, Object> request, boolean dirty, boolean reuseEmpty) {
        if (request != null) {
            if (workspace.loadedCollection == request) return true;
            for (Tab tab : open) if (tab != active && tab.request == request) { select(tab); return true; }
        }
        boolean reuse = reuseEmpty && workspace.loadedCollection == null && !active.sending
            && !workspace.api.isDirty() && workspace.url.getText().isEmpty() && workspace.body.getText().isEmpty();
        if (!reuse && open.size() >= MAX_OPEN) {
            workspace.message("最多可同时打开 " + MAX_OPEN + " 个请求标签页，请先关闭一个。");
            return false;
        }
        if (!reuse) capture();
        switching = true;
        try {
            if (!reuse) active = append();
            active.previous = null;
            active.latest = null;
            active.response = Response.EMPTY;
            tabs.setSelectedComponent(active.page);
            workspace.loadDraft(data);
            workspace.loadedCollection = request;
            workspace.draftProject = workspace.knownProject(project);
            if (dirty) workspace.api.baseline = Collections.emptyList();
            int initialTab = 0;
            if (workspace.body.getText().trim().isEmpty()) {
                if (!workspace.params.getText().trim().isEmpty()) initialTab = 1;
                else if (!workspace.headers.getText().trim().isEmpty()) initialTab = 2;
            }
            workspace.api.requestTabs.setSelectedIndex(initialTab);
            workspace.api.responseTabs.setSelectedIndex(0);
            workspace.api.requestEditor.undo.discardAllEdits();
            render(active);
        } finally { switching = false; }
        refreshTabLabels();
        workspace.api.updateDirty();
        return true;
    }

    private void select(Tab target) {
        if (target == active) return;
        capture();
        activate(target);
    }

    private void activate(Tab target) {
        switching = true;
        try {
            active = target;
            tabs.setSelectedComponent(target.page);
            workspace.loadedCollection = target.request;
            workspace.draftProject = target.project;
            target.draft.restore(workspace);
            target.draft.clearPasswords();
            target.draft = null;
            workspace.api.requestEditor.undo.discardAllEdits();
            render(target);
        } finally { switching = false; }
        refreshTabLabels();
        workspace.api.updateDirty();
    }

    private void refreshTabLabels() {
        for (Tab tab : open) updateLabel(tab, tab == active ? workspace.requestName.getText() : tab.draft.text.get(0));
        tabs.repaint();
    }

    void render(Tab tab) {
        String name = tab == active ? workspace.requestName.getText() : tab.draft.text.get(0);
        updateLabel(tab, name);
        if (tab != active) return;
        workspace.send.setEnabled(!tab.sending);
        workspace.cancel.setEnabled(tab.sending && !tab.cancelRequested);
        workspace.apiResponse.setText(tab.response.body);
        workspace.apiResponse.setCaretPosition(0);
        workspace.apiHeaders.setText(tab.response.headers);
        workspace.apiHeaders.setCaretPosition(0);
        workspace.responseInfo.setText(tab.response.info);
        workspace.responseFile = tab.response.file;
        workspace.api.updateComparison();
    }

    void cancel() {
        if (!active.sending || active.cancelRequested) return;
        active.cancelRequested = true;
        workspace.cancel.setEnabled(false);
        NetworkBridge.Call call=active.call;
        if (call != null) workspace.owner.work.submit(() -> workspace.bridge.cancel(call.id));
        workspace.message("正在取消当前标签页的请求…");
    }

    boolean hasDraftNamed(String project,String name) {
        if(workspace.draftProject.equals(project)&&workspace.requestName.getText().equals(name))return true;
        for(Tab tab:open)if(tab!=active&&tab.project.equals(project)&&tab.draft.text.get(0).equals(name))return true;
        return false;
    }

    Tab find(Map<String, Object> request) {
        if (request == null) return null;
        if (workspace.loadedCollection == request) return active;
        for (Tab tab : open) if (tab.request == request) return tab;
        return null;
    }

    void renamed(Tab tab, String name) {
        if (tab == active) workspace.api.renameLoadedRequest(name);
        else {
            tab.draft.text.set(0, name);
            if (!tab.draft.baseline.isEmpty()) tab.draft.baseline.set(0, name);
            updateLabel(tab, name);
        }
    }

    void removed(Tab tab) {
        if (tab != null) remove(tab);
    }

    private void close(Tab tab) {
        if (tab.sending) { workspace.message("请等待此标签页完成，或先取消请求。"); return; }
        if (tab == active) editorChanged(workspace.api.isDirty());
        if (tab.dirty && JOptionPane.showConfirmDialog(this, "关闭此标签页并丢弃未保存修改？",
            "关闭请求标签页", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION) return;
        remove(tab);
    }

    private void remove(Tab tab) {
        int index = open.indexOf(tab);
        if (index < 0) return;
        switching = true;
        try {
            if (tab.draft != null) tab.draft.clearPasswords();
            open.remove(index);
            tabs.removeTabAt(index);
            if (tab != active) return;
            if (!open.isEmpty()) {
                activate(open.get(Math.min(index, open.size() - 1)));
            } else {
                active = append();
                workspace.resetRequest("");
                render(active);
            }
        } finally { switching = false; }
        workspace.api.updateDirty();
    }

    boolean confirmClose() {
        int dirty = 0;
        for (Tab tab : open) if (tab == active ? workspace.api.isDirty() : tab.dirty) dirty++;
        return dirty == 0 || JOptionPane.showConfirmDialog(this, dirty + " 个请求标签页有未保存修改。仍要退出？",
            "退出 LogLens", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.OK_OPTION;
    }
}

