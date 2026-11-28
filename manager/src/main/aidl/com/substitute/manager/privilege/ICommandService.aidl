package com.substitute.manager.privilege;

interface ICommandService {
    void destroy() = 16777114;
    String getSecureSetting(String key) = 1;
    boolean putSecureSetting(String key, String value) = 2;
    boolean deleteSecureSetting(String key) = 3;
    String execCommand(in String[] args) = 4;
}
