package com.java.bookae.config.controller;

import com.java.bookae.config.FirebaseConfig;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class FirebaseConfigController {

    private final FirebaseConfig firebaseConfig;

    public FirebaseConfigController(FirebaseConfig firebaseConfig) {
        this.firebaseConfig = firebaseConfig;
    }

    @GetMapping("/firebase-config")
    public FirebaseConfig getFirebaseConfig() {
        return firebaseConfig;
    }
}
