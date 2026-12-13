package org.example;

import javafx.application.Application;

public final class Main {
    private Main() {}

    public static void main(String[] args) {
        System.setProperty("pixelcat.home", AppConfig.home().toString());
        Application.launch(PixelCat.class, args);
    }
}
