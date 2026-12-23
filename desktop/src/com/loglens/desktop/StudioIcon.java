package com.loglens.desktop;
import java.awt.*;import javax.swing.*;
/** Original vector icons; names describe their Logcat toolbar actions. */
final class StudioIcon implements Icon {
    final String kind; final Color color; private final boolean customColor;
    StudioIcon(String kind){this.kind=kind;this.color=null;this.customColor=false;}
    StudioIcon(String kind,Color color){this.kind=kind;this.color=color;this.customColor=true;}
    public int getIconWidth(){return 16;}public int getIconHeight(){return 16;}
    public void paintIcon(Component c,Graphics raw,int x,int y){Graphics2D g=(Graphics2D)raw.create();g.translate(x,y);g.scale(.8,.8);g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);Color active=customColor&&color!=null?color:AppTheme.current().iconTint;Color disabled=AppTheme.current().dark?new Color(92,99,114):new Color(189,197,209);g.setColor(c.isEnabled()?active:disabled);g.setStroke(new BasicStroke(1.25f));
        switch(kind){
        case "activity":g.drawArc(5,3,10,12,0,180);g.drawLine(5,8,4,14);g.drawLine(4,14,16,14);g.drawLine(16,14,15,8);g.drawArc(8,14,4,4,180,180);g.setColor(new Color(71,130,231));g.fillOval(14,2,4,4);break;
        case "terminal":g.drawRoundRect(2,3,16,14,3,3);g.drawLine(5,7,8,10);g.drawLine(8,10,5,13);g.drawLine(10,13,15,13);break;
        case "compose":g.drawLine(4,7,4,17);g.drawLine(4,17,15,17);g.drawLine(15,17,15,13);g.drawPolygon(new int[]{7,8,17,15},new int[]{13,9,2,4},4);break;
        case "folder":g.drawPolyline(new int[]{2,2,8,10,17,17},new int[]{16,4,4,7,7,10},6);g.drawPolygon(new int[]{2,5,19,16},new int[]{16,9,9,16},4);break;
        case "translate":g.drawLine(2,5,12,5);g.drawLine(7,2,7,5);g.drawLine(10,5,4,13);g.drawLine(4,8,10,13);g.drawPolyline(new int[]{10,14,18},new int[]{18,8,18},3);g.drawLine(12,14,16,14);break;
        case "json":for(int sign:new int[]{1,-1}){Graphics2D b=(Graphics2D)g.create();if(sign<0){b.translate(20,0);b.scale(-1,1);}b.drawPolyline(new int[]{7,5,5,3,5,5,7},new int[]{2,2,8,10,12,18,18},7);b.dispose();}break;
        case "json-pretty":g.drawLine(3,5,16,5);g.drawLine(7,10,16,10);g.drawLine(3,15,16,15);g.drawPolyline(new int[]{3,5,3},new int[]{8,10,12},3);break;
        case "json-compact":g.drawLine(4,10,16,10);g.drawPolyline(new int[]{7,10,13},new int[]{4,7,4},3);g.drawPolyline(new int[]{7,10,13},new int[]{16,13,16},3);break;
        case "json-eraser":g.drawPolygon(new int[]{3,12,17,8},new int[]{12,3,8,17},4);g.drawLine(6,9,11,14);g.drawLine(8,17,17,17);break;
        case "link":g.rotate(-Math.PI/4,10,10);g.drawRoundRect(3,6,9,7,6,6);g.drawRoundRect(8,6,9,7,6,6);g.drawLine(7,9,13,9);break;
        case "qr":for(int[] pos:new int[][]{{3,3},{12,3},{3,12}}){g.drawRect(pos[0],pos[1],5,5);g.fillRect(pos[0]+2,pos[1]+2,1,1);}g.fillRect(12,12,2,2);g.fillRect(16,12,2,4);g.fillRect(12,16,4,2);break;
        case "throttle":g.drawArc(3,4,14,14,0,180);g.drawLine(4,14,16,14);g.drawLine(10,12,14,7);g.fillOval(8,10,3,3);break;
        case "scenario":g.drawPolygon(new int[]{10,2,18},new int[]{2,17,17},3);g.drawLine(10,7,10,11);g.fillOval(9,13,2,2);break;
        case "batch":for(int yy:new int[]{4,9,14}){g.drawLine(3,yy+1,5,yy+3);g.drawLine(5,yy+3,8,yy-1);g.drawLine(11,yy+1,17,yy+1);}break;
        case "websocket":g.drawLine(3,7,16,7);g.drawLine(12,3,16,7);g.drawLine(12,11,16,7);g.drawLine(17,14,4,14);g.drawLine(8,10,4,14);g.drawLine(8,18,4,14);break;
        case "clear":g.drawRect(6,6,8,10);g.drawLine(4,5,16,5);g.drawLine(8,3,12,3);g.drawLine(8,8,8,14);g.drawLine(12,8,12,14);break;
        case "pause":g.fillRect(5,4,3,12);g.fillRect(12,4,3,12);break;
        case "play":g.fillPolygon(new int[]{6,6,16},new int[]{3,17,10},3);break;
        case "restart":g.drawArc(4,4,12,12,35,295);g.drawLine(14,3,16,8);g.drawLine(16,8,11,8);break;
        case "rotate-left":case "rotate-right":if(kind.equals("rotate-left")){g.translate(20,0);g.scale(-1,1);}g.drawArc(4,4,12,12,35,295);g.drawLine(14,3,16,8);g.drawLine(16,8,11,8);break;
        case "end":g.drawLine(4,4,16,4);g.drawLine(4,7,16,7);g.drawLine(10,8,10,16);g.drawLine(7,13,10,16);g.drawLine(13,13,10,16);g.drawLine(4,18,16,18);break;
        case "wrap":g.drawLine(3,5,17,5);g.drawLine(3,9,14,9);g.drawArc(12,9,5,6,-90,180);g.drawLine(6,15,14,15);g.drawLine(6,15,9,12);g.drawLine(6,15,9,18);break;
        case "format":for(int yy:new int[]{5,10,15})g.drawLine(3,yy,17,yy);g.fillRect(7,3,2,4);g.fillRect(12,8,2,4);g.fillRect(5,13,2,4);break;
        case "previous":g.drawLine(10,4,10,16);g.drawLine(10,4,5,9);g.drawLine(10,4,15,9);break;
        case "next":g.drawLine(10,4,10,16);g.drawLine(10,16,5,11);g.drawLine(10,16,15,11);break;
        case "import":g.drawLine(4,4,4,16);g.drawLine(4,16,16,16);g.drawLine(7,13,16,4);g.drawLine(7,13,7,7);g.drawLine(7,13,13,13);break;
        case "export":g.drawLine(4,7,4,16);g.drawLine(4,16,13,16);g.drawLine(8,12,16,4);g.drawLine(10,4,16,4);g.drawLine(16,4,16,10);break;
        case "proguard":g.setFont(new Font("Segoe UI",Font.PLAIN,12));g.drawString("a,b",2,14);g.drawLine(3,3,14,3);g.drawLine(3,3,3,7);g.drawLine(16,16,10,16);g.setColor(new Color(70,142,243));g.drawLine(16,11,16,16);break;
        case "screenshot":g.drawRoundRect(3,5,14,11,2,2);g.drawLine(6,3,14,3);g.drawOval(7,7,6,6);break;
        case "record":g.drawLine(3,7,3,3);g.drawLine(3,3,7,3);g.drawLine(13,3,17,3);g.drawLine(17,3,17,7);g.drawLine(3,13,3,17);g.drawLine(3,17,7,17);g.drawLine(13,17,17,17);g.drawLine(17,17,17,13);g.setColor(new Color(206,89,89));g.drawOval(6,6,8,8);break;
        case "more":g.fillOval(9,3,2,2);g.fillOval(9,9,2,2);g.fillOval(9,15,2,2);break;
        case "split":g.drawRect(3,3,14,14);g.drawLine(10,3,10,17);break;
        case "save":g.drawRect(4,3,12,14);g.drawRect(7,3,6,5);g.drawRect(7,11,6,6);break;
        case "copy":g.drawRoundRect(7,6,10,12,1,1);g.drawLine(13,3,3,3);g.drawLine(3,3,3,14);g.drawLine(3,14,5,14);g.drawLine(13,3,13,4);break;
        case "open":g.drawLine(3,7,3,16);g.drawLine(3,7,8,7);g.drawLine(8,7,10,9);g.drawLine(10,9,17,9);g.drawPolygon(new int[]{3,6,18,15},new int[]{16,9,9,16},4);break;
        case "search":g.drawOval(3,3,10,10);g.drawLine(12,12,17,17);break;
        case "history":g.drawArc(4,4,12,12,25,295);g.drawLine(3,3,3,8);g.drawLine(3,8,8,8);g.drawLine(10,6,10,10);g.drawLine(10,10,13,12);break;
        case "filter":g.drawPolygon(new int[]{3,17,11,11,8,8},new int[]{4,4,10,16,17,10},6);break;
        case "settings":g.drawOval(5,5,10,10);g.drawOval(8,8,4,4);for(int i=0;i<8;i++){double a=i*Math.PI/4;g.drawLine((int)(10+6*Math.cos(a)),(int)(10+6*Math.sin(a)),(int)(10+8*Math.cos(a)),(int)(10+8*Math.sin(a)));}break;
        case "chevron":g.drawLine(5,8,10,13);g.drawLine(10,13,15,8);break;
        case "chevronLeft":g.drawLine(12,5,7,10);g.drawLine(7,10,12,15);break;
        case "chevronRight":g.drawLine(7,5,12,10);g.drawLine(12,10,7,15);break;
        case "network":g.drawRect(7,2,6,5);g.drawLine(10,7,10,11);g.drawLine(4,11,16,11);g.drawLine(4,11,4,14);g.drawLine(16,11,16,14);g.drawRect(1,14,6,4);g.drawRect(13,14,6,4);break;
        case "browser":g.drawOval(2,2,16,16);g.drawOval(6,2,8,16);g.drawLine(2,10,18,10);g.drawArc(4,4,12,6,180,180);g.drawArc(4,10,12,6,0,180);break;
        case "xmind":g.drawRoundRect(2,7,6,6,2,2);g.drawLine(8,10,11,5);g.drawLine(8,10,13,10);g.drawLine(8,10,11,15);g.drawRoundRect(12,3,6,4,2,2);g.drawRoundRect(13,8,5,4,2,2);g.drawRoundRect(12,13,6,4,2,2);break;
        case "send":g.drawPolygon(new int[]{2,18,12,9},new int[]{3,3,18,10},4);g.drawLine(9,10,18,3);break;
        case "phone":g.drawRoundRect(5,2,10,16,2,2);g.drawLine(8,15,12,15);break;
        case "close":g.drawLine(6,6,14,14);g.drawLine(14,6,6,14);break;
        case "add":g.drawLine(10,4,10,16);g.drawLine(4,10,16,10);break;
        case "star-filled":g.fillPolygon(new int[]{10,12,18,14,15,10,5,6,2,8},new int[]{2,7,7,11,17,14,17,11,7,7},10);break;
        case "star":g.drawPolygon(new int[]{10,12,18,14,15,10,5,6,2,8},new int[]{2,7,7,11,17,14,17,11,7,7},10);break;
        default:g.drawOval(4,4,12,12);g.drawLine(10,7,10,12);g.fillOval(9,14,2,2);
        }g.dispose();
    }
}
