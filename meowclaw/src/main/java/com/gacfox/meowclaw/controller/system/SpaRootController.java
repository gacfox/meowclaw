package com.gacfox.meowclaw.controller.system;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * 显式注册 GET /，避免 A2A Starter 的 POST / 映射使根页面被判定为请求方法不支持。
 */
@Controller
public class SpaRootController {
    @GetMapping("/")
    public String index() {
        return "forward:/index.html";
    }
}
