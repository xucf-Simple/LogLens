package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.io.IOException;
import java.time.LocalTime;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.Future;

final class ForegroundActivityPanel extends JPanel {
    private final ApplicationBar bar;
    private final ApplicationService.Target target;
    final JLabel info = new JLabel(" "), status = new JLabel(" ");
    final JTextArea activity = new JTextArea(3, 32);
    final JButton refresh = new JButton("刷新"), copy = new JButton("复制组件");
    final JButton recordButton=new JButton("开始记录"), copyHistory=new JButton("复制记录");
    private final JTextArea historyView=new JTextArea(7,32);
    private final JScrollPane historyScroll=new JScrollPane(historyView);
    private final ActivityHistory history=new ActivityHistory();
    private final Timer polling=new Timer(1000,e->read());
    private boolean recording;
    private boolean invalidated;
    boolean activeForTest;
    private JDialog dialog;
    private Future<?> pending;
    private ForegroundActivity current;
    private long revision;

    ForegroundActivityPanel(ApplicationBar bar, ApplicationService.Target target) {
        super(new BorderLayout(0, 12));
        this.bar = bar;
        this.target = target;
        setBorder(BorderFactory.createEmptyBorder(16, 18, 14, 18));

        JPanel header = new JPanel(new GridLayout(0, 1, 0, 5));
        header.setOpaque(false);
        JLabel device = new JLabel(target.device.label);
        device.putClientProperty("html.disable", true);
        device.setForeground(Desktop.MUTED);
        info.putClientProperty("html.disable", true);
        info.setFont(info.getFont().deriveFont(Font.BOLD, 15f));
        header.add(device);
        header.add(info);
        add(header, BorderLayout.NORTH);

        activity.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        activity.setEditable(false);
        activity.setLineWrap(true);
        activity.setWrapStyleWord(false);
        activity.setMargin(new Insets(8, 9, 8, 9));
        activity.setBackground(Desktop.PANEL);
        JScrollPane scroll = new JScrollPane(activity);
        scroll.setBorder(BorderFactory.createLineBorder(Desktop.BORDER));
        JPanel content=new JPanel(new BorderLayout(0,8));
        content.add(scroll,BorderLayout.NORTH);
        historyView.setEditable(false);
        historyView.setLineWrap(true);
        historyView.setFont(activity.getFont());
        historyView.setMargin(new Insets(7,9,7,9));
        historyScroll.setBorder(BorderFactory.createTitledBorder("Activity 变化"));
        historyScroll.setVisible(false);
        content.add(historyScroll);
        add(content);

        JPanel footer = new JPanel(new BorderLayout(0, 6));
        footer.setOpaque(false);
        status.putClientProperty("html.disable", true);
        status.setForeground(Desktop.MUTED);
        footer.add(status, BorderLayout.NORTH);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        actions.setOpaque(false);
        actions.add(refresh);
        actions.add(copy);
        actions.add(recordButton);
        actions.add(copyHistory);
        footer.add(actions);
        add(footer, BorderLayout.SOUTH);

        refresh.addActionListener(e -> read());
        copy.addActionListener(e -> copy());
        recordButton.addActionListener(e->{
            if(recording)stopRecording(true);else startRecording();
        });
        copyHistory.setVisible(false);
        copyHistory.setEnabled(false);
        copyHistory.addActionListener(e->{
            try{ApplicationBar.copy(history.text());status.setText("已复制 Activity 变化记录");}
            catch(IllegalStateException|SecurityException error){status.setText("剪贴板暂不可用");}
        });
        copy.setEnabled(false);
    }

    void showFrom(JButton anchor) {
        dialog = new JDialog(bar.owner.frame, "当前 Activity", false);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.setContentPane(this);
        dialog.getRootPane().registerKeyboardAction(e -> close(), KeyStroke.getKeyStroke("ESCAPE"),
            JComponent.WHEN_IN_FOCUSED_WINDOW);
        ItemListener selection = e -> deviceChanged();
        bar.session.device.addItemListener(selection);
        dialog.addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent e) {
                stopRecording(false);
                cancelRead();
                bar.session.device.removeItemListener(selection);
            }
        });
        dialog.pack();
        dialog.setResizable(false);
        if (anchor.isShowing()) position(anchor);
        else dialog.setLocationRelativeTo(bar.owner.frame);
        dialog.setVisible(true);
        read();
    }

    void close() {
        stopRecording(false);
        cancelRead();
        if (dialog != null) dialog.dispose();
    }

    private void position(JComponent anchor) {
        GraphicsConfiguration monitor = anchor.getGraphicsConfiguration();
        Rectangle area = monitor.getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(monitor);
        area = new Rectangle(area.x + insets.left, area.y + insets.top,
            area.width - insets.left - insets.right, area.height - insets.top - insets.bottom);
        Point point = anchor.getLocationOnScreen();
        int x = point.x + anchor.getWidth() - dialog.getWidth();
        int y = point.y + anchor.getHeight() + 6;
        if (y + dialog.getHeight() > area.y + area.height) y = point.y - dialog.getHeight() - 6;
        dialog.setLocation(Math.max(area.x, Math.min(x, area.x + area.width - dialog.getWidth())),
            Math.max(area.y, Math.min(y, area.y + area.height - dialog.getHeight())));
    }

    boolean targetSelected() {
        Desktop.DeviceInfo device = bar.device();
        return device != null && device.online && bar.sameDevice(target);
    }

    private boolean isPanelActive() {
        return activeForTest || (dialog != null && dialog.isDisplayable());
    }

    void deviceChanged() {
        if (!isPanelActive() || bar.session.updating) return;
        if (!targetSelected()) {
            invalidateSelection();
        } else {
            recordButton.setEnabled(true);
            if (invalidated) {
                invalidated = false;
                if (!recording) {
                    refresh.setEnabled(true);
                    if (dialog != null && dialog.isDisplayable()) read();
                }
            } else if (current == null && pending == null && !recording) {
                refresh.setEnabled(true);
            }
        }
    }

    private void startRecording(){
        if(!targetSelected()){invalidateSelection();return;}
        cancelRead();
        history.clear();historyView.setText("");
        recording=true;
        recordButton.setText("停止记录");
        refresh.setEnabled(false);
        copyHistory.setVisible(true);copyHistory.setEnabled(false);
        historyScroll.setVisible(true);
        if(dialog!=null){
            dialog.pack();
            if(bar.more.isShowing())position(bar.more);
        }
        polling.start();
        read();
    }

    private void stopRecording(boolean report){
        if(!recording)return;
        recording=false;
        polling.stop();
        cancelRead();
        recordButton.setText("开始记录");
        refresh.setEnabled(targetSelected());
        if(report){
            status.setText("已停止记录 · "+history.size()+" 条");
            String trace=history.size()==0?"未捕获到前台 Activity 切换":("共记录 "+history.size()+" 条页面切换：\n"+history.text());
            bar.owner.workspace.toolActivity.applicationDetails("记录 Activity 变化","完成",
                current==null?"":current.packageId,trace);
        }
    }

    private void invalidateSelection() {
        invalidated = true;
        stopRecording(false);
        cancelRead();
        clearResult("设备已离线或已切换", "重新打开面板可查看当前设备");
        refresh.setEnabled(false);
        recordButton.setEnabled(false);
    }

    private void cancelRead() {
        revision++;
        if (pending != null) {
            pending.cancel(true);
            pending = null;
        }
    }

    private void read() {
        if (!targetSelected()) { invalidateSelection(); return; }
        if (pending != null) return;
        boolean sample=recording;
        if(!sample)clearResult("正在读取前台页面…", " ");
        refresh.setEnabled(false);
        long ticket = ++revision;
        pending = bar.owner.work.submit(() -> {
            ForegroundActivity value = null;
            boolean failed = false;
            try { value = bar.service.foregroundActivity(target); }
            catch (IOException e) { failed = true; }
            ForegroundActivity result = value;
            boolean unavailable = failed;
            SwingUtilities.invokeLater(() -> {
                if (ticket != revision || dialog == null || !dialog.isDisplayable()) return;
                pending = null;
                if (!targetSelected()) { invalidateSelection(); return; }
                refresh.setEnabled(!sample);
                if (unavailable) clearResult("读取失败", sample?"记录中 · 等待下次读取":"请检查设备连接及 USB 调试授权");
                else if (result == null) clearResult("暂无前台 Activity", sample?"记录中 · 等待前台页面":"请解锁设备或打开应用后刷新");
                else render(result);
                if(sample){
                    if(result!=null){
                        if(history.add(result,System.currentTimeMillis())){
                            historyView.setText(history.text());
                            historyView.setCaretPosition(historyView.getDocument().getLength());
                        }
                        status.setText("记录中 · 每秒尝试读取 · "+history.size()+" 条");
                        copyHistory.setEnabled(true);
                    }else history.gap();
                }else if(result!=null){
                    String infoText="包名："+result.packageId+"\nActivity："+result.component()
                        +"\n来源："+(result.focusedWindow?"窗口焦点":"前台 Resumed");
                    bar.owner.workspace.toolActivity.applicationDetails("查看当前 Activity","完成",result.packageId,infoText);
                }else{
                    bar.owner.workspace.toolActivity.application("查看当前 Activity","失败","",null,"");
                }
            });
        });
    }

    private void clearResult(String title, String message) {
        current = null;
        info.setText(title);
        info.setToolTipText(null);
        activity.setText("");
        status.setText(message);
        copy.setEnabled(false);
    }

    void render(ForegroundActivity value) {
        invalidated = false;
        current = value;
        AppInfo selected = target.app;
        boolean sameApp = selected != null && selected.id.equals(value.packageId);
        String label = (value.focusedWindow ? "窗口焦点 · " : "前台应用 · ") + (sameApp ? selected.name : value.packageId);
        info.setText(label);
        info.setToolTipText(value.packageId);
        activity.setText(value.component());
        activity.setCaretPosition(0);
        status.setText((selected != null && !sameApp ? "前台包名与选中应用不同 · " : "读取于 ") +
            LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")));
        copy.setEnabled(true);
    }

    static final class ActivityHistory{
        private static final DateTimeFormatter TIME=DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneId.systemDefault());
        private final ArrayDeque<String> lines=new ArrayDeque<>();
        private String last="";
        boolean add(ForegroundActivity value,long time){
            String component=value.component();
            if(component.equals(last))return false;
            last=component;
            lines.add(TIME.format(Instant.ofEpochMilli(time))+"  "+component+(value.focusedWindow?"  （窗口焦点）":""));
            if(lines.size()>200)lines.removeFirst();
            return true;
        }
        void gap(){last="";}
        void clear(){lines.clear();gap();}
        int size(){return lines.size();}
        String text(){return String.join("\n",lines);}
    }

    private void copy() {
        if (!targetSelected()) { invalidateSelection(); return; }
        if (current == null) return;
        try {
            ApplicationBar.copy(current.component());
            status.setText("已复制包名和 Activity");
            bar.owner.workspace.toolActivity.applicationDetails("复制 Activity","完成",current.packageId,
                "已复制前台 Activity：\n"+current.component());
        } catch (IllegalStateException | SecurityException e) {
            status.setText("剪贴板暂不可用，请重试");
        }
    }
}
