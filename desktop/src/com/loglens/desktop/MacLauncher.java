package com.loglens.desktop;
import java.nio.channels.*;
import java.nio.file.*;
import javax.swing.*;
/** Mac app lifetime lock; data is outside the read-only application bundle. */
public final class MacLauncher {
    private static FileChannel channel;private static FileLock lock;
    public static void main(String[] args)throws Exception{
        Path folder=Platform.defaultDataRoot();Files.createDirectories(folder);channel=FileChannel.open(folder.resolve(".instance.lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);lock=channel.tryLock();
        if(lock==null){channel.close();if(ExternalOpen.forwardToRunningInstance(args))return;JOptionPane.showMessageDialog(null,"日志镜已经打开。","日志镜 · LogLens",JOptionPane.INFORMATION_MESSAGE);return;}
        Runtime.getRuntime().addShutdownHook(new Thread(()->{ExternalOpen.shutdown();try{lock.release();channel.close();}catch(Exception ignored){}},"loglens-mac-lock"));installQuitHandler();ExternalOpen.installPlatformHandlers();Desktop.main(args);
    }
    static void installQuitHandler(){try{
        Class<?> type=Class.forName("java.awt.desktop.QuitHandler");Object handler=java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},(proxy,method,args)->{
            if(method.getName().equals("handleQuitRequestWith")){
                Class.forName("java.awt.desktop.QuitResponse").getMethod("cancelQuit").invoke(args[1]);
                SwingUtilities.invokeLater(()->{for(java.awt.Window window:java.awt.Window.getWindows())if(window instanceof JFrame&&window.isVisible()&&((JFrame)window).getTitle().equals(Desktop.WINDOW_TITLE)){window.dispatchEvent(new java.awt.event.WindowEvent(window,java.awt.event.WindowEvent.WINDOW_CLOSING));break;}});
            }return null;
        });java.awt.Desktop.class.getMethod("setQuitHandler",type).invoke(java.awt.Desktop.getDesktop(),handler);
    }catch(Exception ignored){}}

}
