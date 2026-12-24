package com.jarvis.agent;

interface IShellService {
    void destroy() = 16777114;
    String runCommand(String command) = 1;
}
