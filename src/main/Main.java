package main;

import web.Dashboard;
import java.awt.Desktop;
import java.net.URI;
import java.io.IOException;

public class Main {
    public static void main(String[] args) throws Exception {
        URI url;
        Dashboard dashboard;
        try {
            dashboard = new Dashboard();
            url = dashboard.start();
        } catch (IOException e) {
            System.err.println("TraceForge could not start. " + e.getMessage());
            System.exit(1);
            return;
        }
        System.out.println("TraceForge is running at "+url+"  |  Press Ctrl+C to stop.");
        dashboard.printSetup();
        try {
            if(Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE))
                Desktop.getDesktop().browse(url);
            else if(System.getProperty("os.name").toLowerCase().contains("linux") && System.getenv("DISPLAY")!=null)
                new ProcessBuilder("xdg-open",url.toString()).start();
        } catch(Exception e){System.out.println("Open the address above in your browser.");}
    }
}
