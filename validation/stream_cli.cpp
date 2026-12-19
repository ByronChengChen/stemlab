#include "separation.hpp"
#include <iostream>
int main(int argc,char**argv){
    if(argc!=4)return 2;
    try{stemlab::separate(argv[1],argv[2],argv[3],[](float p){std::cout<<p<<std::endl;},[]{return false;});}
    catch(const std::exception&e){std::cerr<<e.what()<<std::endl;return 1;}
}
