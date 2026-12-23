package com.smartwater;
import com.smartwater.service.AccraNetworkFactory;
import com.smartwater.service.WaterNetworkService;
import com.smartwater.ui.MainFrame;
import javax.swing.*;

public class SmartWaterApp {

    public static void main(String[] args) {
        // Use the host operating system's Swing look and feel when that theme is available.
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {}
        // Build the complete Accra graph and its starter data through the reusable topology factory.
        WaterNetworkService service = AccraNetworkFactory.createDemoService();
        // Create and show Swing widgets on the Event Dispatch Thread as required by Swing.
        SwingUtilities.invokeLater(() -> {
            MainFrame mainFrame = new MainFrame(service);
            mainFrame.setVisible(true);
        });
    }
}