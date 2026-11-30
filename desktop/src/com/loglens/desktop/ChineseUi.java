package com.loglens.desktop;
import java.util.Locale;
import javax.swing.*;

/** Chinese display names are kept separate from protocol IDs and saved preset names. */
final class ChineseUi {
    static void locale(){Locale.setDefault(Locale.SIMPLIFIED_CHINESE);JComponent.setDefaultLocale(Locale.SIMPLIFIED_CHINESE);UIManager.getDefaults().setDefaultLocale(Locale.SIMPLIFIED_CHINESE);}
    static void defaults(){UIManager.put("OptionPane.okButtonText","确定");UIManager.put("OptionPane.cancelButtonText","取消");UIManager.put("OptionPane.yesButtonText","是");UIManager.put("OptionPane.noButtonText","否");UIManager.put("FileChooser.openButtonText","打开");UIManager.put("FileChooser.saveButtonText","保存");UIManager.put("FileChooser.cancelButtonText","取消");UIManager.put("FileChooser.openDialogTitleText","打开文件");UIManager.put("FileChooser.saveDialogTitleText","保存文件");ToolTipManager tips=ToolTipManager.sharedInstance();tips.setEnabled(true);tips.setInitialDelay(200);tips.setReshowDelay(50);tips.setDismissDelay(15000);}
    static String format(String value){return "Standard".equals(value)?"标准视图":"Compact".equals(value)?"紧凑视图":"自定义视图";}
    static String state(String value){switch(value){case "offline":return "离线";case "unauthorized":return "尚未授权";case "authorizing":return "等待授权";case "recovery":return "恢复模式";case "sideload":return "安装模式";case "device":return "已连接";default:return "不可用";}}
    static String action(String value){return "kill".equals(value)?"终止进程":"force-stop".equals(value)?"强行停止应用":"触发应用崩溃";}
    static String tab(String value){return value.matches("Logcat(?: \\d+)?")?value.replaceFirst("^Logcat","日志"):value;}
}
