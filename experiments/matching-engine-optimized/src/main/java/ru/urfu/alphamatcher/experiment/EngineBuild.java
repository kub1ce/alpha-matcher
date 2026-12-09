package ru.urfu.alphamatcher.experiment;

import java.util.Properties;

/** Maven-filtered identity of this immutable engine artifact, also available in classes-directory runs. */
public final class EngineBuild {
    public static final String VERSION=version();
    private EngineBuild() { }
    private static String version() {
        var p=new Properties();
        try(var in=EngineBuild.class.getResourceAsStream("/engine-build.properties")) {
            if(in==null)throw new IllegalStateException("Missing engine build identity");p.load(in);
            String version=p.getProperty("version","");
            if(!version.matches("[0-9]+\\.[0-9]+\\.[0-9]+-[a-z0-9-]+"))throw new IllegalStateException("Unresolved engine build identity");
            return version;
        } catch(Exception e){throw new ExceptionInInitializerError(e);}
    }
}
