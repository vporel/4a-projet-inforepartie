package com.inforepartie.projet.web.controller;

import com.inforepartie.projet.service.UserService;
import com.inforepartie.projet.web.dto.UserLoginForm;
import com.inforepartie.projet.web.dto.UserRegistrationForm;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;

@Controller
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    @GetMapping("/login")
    public String loginPage(Model model) {
        model.addAttribute("loginForm", new UserLoginForm());

        return "login";
    }

    @GetMapping("/register")
    public String registerPage(Model model) {
        model.addAttribute("registrationForm", new UserRegistrationForm());

        return "register";
    }

    @PostMapping("/register")
    public String register(@AuthenticationPrincipal UserDetails user,
            @Valid @ModelAttribute("registrationForm") UserRegistrationForm registrationForm,
           BindingResult bindingResult) {
        if(user != null)    {
            return "redirect:/";
        }
        if (bindingResult.hasErrors()) {
            return "register";
        }
        if(!validateRegistrationForm(registrationForm, bindingResult)) {
            return "register";
        }

        userService.register(
                registrationForm.getUsername(),
                registrationForm.getEmail(),
                registrationForm.getPassword()
        );

        return "redirect:/login";
    }

    private boolean validateRegistrationForm(UserRegistrationForm registrationForm, BindingResult bindingResult) {
        if(!registrationForm.getPassword().equals(registrationForm.getConfirmPassword())) {
            bindingResult.rejectValue("password", "password.mismatch", "Les mots de passe ne correspondent pas");
            return false;
        }
        if(userService.usernameExists(registrationForm.getUsername())) {
            bindingResult.rejectValue("username", "username.duplicate", "Ce nom d'utilisateur est déjà utilisé");
            return false;
        }
        if(userService.emailExists(registrationForm.getEmail())) {
            bindingResult.rejectValue("email", "email.duplicate", "Cette adresse e-mail est déjà utilisée");
            return false;
        }
        return true;
    }
}
