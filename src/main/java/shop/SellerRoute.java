package shop;

import org.springframework.web.bind.annotation.*;

@org.springframework.stereotype.Controller
class SellerRoute {
  @GetMapping({"/seller", "/lab"})
  String view() {
    return "forward:/index.html";
  }
}
