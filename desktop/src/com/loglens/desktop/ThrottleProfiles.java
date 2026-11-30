package com.loglens.desktop;

import java.awt.*;
import java.math.BigDecimal;
import java.util.*;
import javax.swing.*;

/** User-provided screenshot values. Only supported bandwidth/latency parameters are applied. */
final class ThrottleProfiles {
    static final class Profile {
        final String name;final double download,upload;final int utilization,latency,mtu;
        Profile(String name,double download,double upload,int utilization,int latency,int mtu){this.name=name;this.download=download;this.upload=upload;this.utilization=utilization;this.latency=latency;this.mtu=mtu;}
        double effective(double value){return BigDecimal.valueOf(value).multiply(BigDecimal.valueOf(utilization)).movePointLeft(2).doubleValue();}
        void apply(NetworkWorkspace n){n.preset(effective(download),effective(upload),latency);}
        boolean matches(NetworkWorkspace n){return n.throttleEnabled.isSelected()&&Double.compare(((Number)n.down.getValue()).doubleValue(),effective(download))==0&&Double.compare(((Number)n.up.getValue()).doubleValue(),effective(upload))==0&&((Number)n.latency.getValue()).intValue()==latency&&((Number)n.jitter.getValue()).intValue()==0;}
        String hint(){return utilization==70?"70% 利用率已折算为有效带宽：下载 "+number(effective(download))+" / 上传 "+number(effective(upload))+" kbps。":"下载 "+number(download)+" / 上传 "+number(upload)+" kbps，额外往返延迟 "+latency+" ms。";}
        String tooltip(){return "模拟参考："+name+"；标称下载 "+number(download)+" / 上传 "+number(upload)+" kbps；利用率 "+utilization+"%；额外往返延迟 "+latency+" ms，抖动 0 ms；"+(mtu>0?"截图 MTU "+mtu+" bytes（仅参考，当前不模拟）；可靠性/稳定性 100%（不注入丢包或质量波动）；":"")+"可继续调整，点击“应用弱网设置”后生效";}
        public String toString(){return name;}
    }
    static final Profile THREE_G=new Profile("3G",4096,1024,100,120,576),FOUR_G=new Profile("4G",16384,8192,100,80,576);
    static final Profile[] REFERENCE={
        new Profile("56 kbps Modem",57.6,33.6,70,250,576),new Profile("256 kbps ISDN/DSL",256,256,100,40,1500),new Profile("512 kbps ISDN/DSL",512,512,100,40,1500),
        new Profile("2 Mbps ADSL",2048,512,100,40,1500),new Profile("8 Mbps ADSL2",8192,1024,100,40,1500),new Profile("16 Mbps ADSL2+",16384,1024,100,20,1500),
        new Profile("32 Mbps VDSL",32768,8192,100,20,1500),new Profile("32 Mbps Fibre",32768,32768,100,4,1500),new Profile("100 Mbps Fibre",102400,102400,100,4,1500),THREE_G,FOUR_G
    };
    static final Profile[] QUICK={new Profile("2G",256,128,100,800,0),THREE_G,FOUR_G,new Profile("WiFi",30000,15000,100,20,0)};
    static String number(double value){return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();}
    static JPanel quick(NetworkWorkspace n){
        JPanel presets=ToolLayout.row();presets.setName("throttle-quick-presets");ButtonGroup group=new ButtonGroup();Map<JToggleButton,Profile> buttons=new LinkedHashMap<>();
        for(Profile profile:QUICK){JToggleButton button=new JToggleButton(profile.name);button.setName("throttle-preset-"+profile.name.toLowerCase(Locale.ROOT));button.setFont(new Font("Microsoft YaHei UI",Font.PLAIN,14));button.setMargin(new Insets(6,12,6,12));button.getAccessibleContext().setAccessibleName(profile.name+" 弱网预设");button.setToolTipText(profile.tooltip());button.addActionListener(event->profile.apply(n));group.add(button);buttons.put(button,profile);presets.add(button);}
        ToolLayout.watch(()->{for(Map.Entry<JToggleButton,Profile> entry:buttons.entrySet())if(entry.getValue().matches(n)){group.setSelected(entry.getKey().getModel(),true);return;}group.clearSelection();},n.throttleEnabled,n.down,n.up,n.latency,n.jitter);return presets;
    }
    static JPanel more(NetworkWorkspace n){
        JComboBox<Object> select=new JComboBox<>();select.addItem("自定义 / 快捷档位");for(Profile profile:REFERENCE)select.addItem(profile);select.setName("throttle-more-presets");select.getAccessibleContext().setAccessibleName("更多限速预设");select.setPreferredSize(new Dimension(200,32));select.setMinimumSize(new Dimension(100,32));
        JLabel hint=ToolLayout.label("",12,false);hint.setName("throttle-profile-note");hint.setForeground(ToolLayout.MUTED);boolean[] syncing={false};
        select.addActionListener(event->{if(syncing[0])return;Object item=select.getSelectedItem();if(item instanceof Profile)((Profile)item).apply(n);});
        ToolLayout.watch(()->{syncing[0]=true;try{Profile matched=null;int index=0;for(int i=0;i<REFERENCE.length;i++)if(REFERENCE[i].matches(n)){matched=REFERENCE[i];index=i+1;break;}select.setSelectedIndex(index);String note=matched==null?"可选择更多限速预设；确认参数和作用范围后点击应用。":matched.hint();hint.setText(note);hint.setToolTipText(matched==null?note:matched.tooltip());select.setToolTipText(hint.getToolTipText());}finally{syncing[0]=false;}},n.throttleEnabled,n.down,n.up,n.latency,n.jitter);
        JPanel panel=new JPanel(new BorderLayout(0,5));panel.setOpaque(false);JPanel choice=new JPanel(new BorderLayout(8,0));choice.setOpaque(false);JLabel label=ToolLayout.label("更多预设",12,false);label.setLabelFor(select);choice.add(label,BorderLayout.WEST);choice.add(select);panel.add(choice,BorderLayout.NORTH);panel.add(ToolLayout.wrap(hint));return panel;
    }
}
