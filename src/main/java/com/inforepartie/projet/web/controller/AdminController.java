package com.inforepartie.projet.web.controller;

import com.inforepartie.projet.domain.entity.User;
import com.inforepartie.projet.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.server.ResponseStatusException;

@Controller
@RequestMapping("/admin")
@RequiredArgsConstructor
public class AdminController {

    private final UserService userService;

    @GetMapping("")
    public String adminHome() {
        return "redirect:/admin/users";
    }

    @GetMapping("/users")
    public String listUsers(Model model) {
        model.addAttribute("users", userService.getAllUsers());

        return "admin/users";
    }

    @PostMapping("/users/{userId}/enable")
    public String enableUser(@PathVariable Long userId, @AuthenticationPrincipal UserDetails userDetails) {
        User user = userService.getUserById(userId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if(user.getUsername().equals(userDetails.getUsername())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vous ne pouvez pas activer votre propre compte");
        }
        userService.enableUser(userId);
        return "redirect:/admin/users";
    }

    @PostMapping("/users/{userId}/disable")
    public String disableUser(@PathVariable Long userId, @AuthenticationPrincipal UserDetails userDetails) {
        User user = userService.getUserById(userId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if(user.getUsername().equals(userDetails.getUsername())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vous ne pouvez pas désactiver votre propre compte");
        }
        userService.disableUser(userId);
        return "redirect:/admin/users";
    }
}
