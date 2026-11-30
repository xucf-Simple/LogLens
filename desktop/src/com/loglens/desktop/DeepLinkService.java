package com.loglens.desktop;

import java.io.IOException;
import java.util.*;

/** Explicit VIEW action on a captured target; never changes the desktop's log session. */
final class DeepLinkService {
    final ApplicationService applications;
    DeepLinkService(ApplicationService applications){this.applications=applications;}
    String open(ApplicationService.Target target,String input)throws Exception{
        ApplicationService.requireAndroid(target);String link=DeepLinkModel.validate(input);
        if(target.app!=null&&!AppInfo.validId(target.app.id))throw new IOException("目标应用包名无效");
        List<String> command=new ArrayList<>(Arrays.asList("shell","am","start","-W","-a","android.intent.action.VIEW","-d",ApplicationService.shellQuote(link)));
        if(target.app!=null){command.add("-p");command.add(target.app.id);}
        String result=applications.android(target,30000,command.toArray(new String[0]));
        if(java.util.regex.Pattern.compile("(?im)^\\s*Status:\\s*(?!ok\\s*$)\\S+").matcher(result).find())throw new IOException(result.trim());
        return result;
    }
}
