// Render the dial's sculpted reflective surface. g++ -O3 tools/glass.cpp -o /tmp/dial && /tmp/dial > /tmp/dial.pgm
#include <cmath>
#include <cstdio>
#include <algorithm>
using namespace std;
constexpr int n=1024;
double form(double x,double y){
    double a=atan2(y,x),r=hypot(x,y);
    double t=(r-.738-.034*sin(3*a+.5)-.024*cos(2*a-.8))/(.182+.042*sin(3*a+.1)+.015*sin(5*a));
    if(abs(t)>=1)return 0;
    double h=sqrt(1-t*t);
    return .17*h*(1+.23*sin(3*a)+.125*cos(5*a+3*t)+.065*sin(4*a-6*t)+.023*cos(7*a+11*t));
}
double light(double x,double y){
    if(form(x,y)==0)return 0;
    double u=(form(x-.001,y)-form(x+.001,y))*500;
    double v=(form(x,y-.001)-form(x,y+.001))*500;
    double d=2/(1+u*u+v*v),X=u*d,Y=v*d,Z=d-1;
    auto spec=[](double c,double w){return exp(-(c*c)/(w*w));};
    double p=.43*X+.81*Y+.4*Z;
    double q=.8*X-.45*Y+.3*Z;
    double c=.034+.045*(1-Z)+.15*spec(p+.62,.34)+.39*spec(p+.71,.11)+.46*spec(p+.81,.027)
        +.93*spec(q-.87,.05)+.38*spec(q-.74,.014)+.24*spec(p-.69,.12)+.62*spec(p-.76,.025)
        +.56*spec(q+.79,.045)+.4*spec(Z+.87,.073)+.10*spec(Z-.91,.09);
    return min(c,1.)*255;
}
int main(){
    printf("P5\n%d %d\n255\n",n,n);
    for(int j=0;j<n;j++)for(int i=0;i<n;i++){
        double s=0;
        for(int k=0;k<4;k++)s+=light((i+.25+.5*(k%2))*2/n-1,(j+.25+.5*(k/2))*2/n-1);
        putchar(int(s/4));
    }
}
