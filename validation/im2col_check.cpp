#include "conv.hpp"
int main(){
 Eigen::Tensor3dXf input(8,256,128); input.setRandom();
 auto run=[&](){return demucscpp::im2col<3,3,1,1,1,1,1,1>(input);};
 omp_set_dynamic(0);omp_set_num_threads(1);auto a=run();
 bench8::clear();omp_set_num_threads(2);auto b=run();
 std::cout<<bench8::summary()<<std::endl;
 return !(a==b && bench8::team==2 && bench8::cpu[1]>0);
}
